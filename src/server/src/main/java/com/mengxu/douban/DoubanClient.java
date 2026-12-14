package com.mengxu.douban;

import com.mengxu.douban.model.City;
import com.mengxu.douban.model.Movie;
import com.mengxu.douban.model.MovieFeed;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public final class DoubanClient {
    private static final String BASE_URL = "https://movie.douban.com";
    private static final Duration FEED_TTL = Duration.ofMinutes(5);
    private static final Duration DETAIL_TTL = Duration.ofMinutes(30);
    private static final Duration CITY_TTL = Duration.ofHours(12);
    private static final Pattern SUBJECT_PATTERN = Pattern.compile("/subject/(\\d+)/?");
    private static final Pattern DETAIL_FIELD_PATTERN = Pattern.compile(
            "(?s)(?:^|\\s)([^:\\s]{1,12}):\\s*(.*?)(?=\\s+[^:\\s]{1,12}:\\s|$)"
    );

    private final HttpClient httpClient;
    private final Map<String, TimedValue<MovieFeed>> feedCache = new ConcurrentHashMap<>();
    private final Map<String, TimedValue<Movie>> detailCache = new ConcurrentHashMap<>();
    private final Map<String, TimedValue<List<City>>> cityCache = new ConcurrentHashMap<>();
    private final boolean offlineMode = "1".equals(System.getenv("DOUBAN_TOOL_OFFLINE"));

    public DoubanClient() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(7))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public List<City> cities() {
        TimedValue<List<City>> cached = cityCache.get("all");
        if (cached != null && !cached.expired()) {
            return cached.value();
        }

        List<City> cities = defaultCities();
        if (!offlineMode) {
            try {
                Document document = fetchDocument(cityPageUrl("beijing"));
                Elements links = document.select("#city a[href*=/cinema/nowplaying/]");
                Map<String, City> cityMap = new LinkedHashMap<>();
                for (Element link : links) {
                    String href = link.attr("href");
                    Matcher matcher = Pattern.compile("/cinema/nowplaying/([a-zA-Z0-9_-]+)/")
                            .matcher(href);
                    String name = normalize(link.text());
                    if (matcher.find() && !name.isBlank()) {
                        String code = matcher.group(1).toLowerCase(Locale.ROOT);
                        cityMap.putIfAbsent(code, new City(code, name));
                    }
                }
                for (City city : cities) {
                    cityMap.putIfAbsent(city.code(), city);
                }
                if (cityMap.size() > cities.size()) {
                    cities = new ArrayList<>(cityMap.values());
                }
            } catch (Exception ignored) {
                // The curated city list remains usable when Douban's navigation changes.
            }
        }

        cityCache.put("all", new TimedValue<>(List.copyOf(cities), Instant.now().plus(CITY_TTL)));
        return cities;
    }

    public Optional<String> cityName(String code) {
        return cities().stream()
                .filter(city -> city.code().equals(code))
                .map(City::name)
                .findFirst();
    }

    public MovieFeed movies(String cityCode, boolean forceRefresh) {
        String normalizedCity = normalizeCode(cityCode);
        TimedValue<MovieFeed> cached = feedCache.get(normalizedCity);
        if (!forceRefresh && cached != null && !cached.expired()) {
            return cached.value();
        }

        if (offlineMode) {
            return MovieFeed.demo(
                    DemoData.movies(),
                    "当前已启用离线演示模式，关闭 DOUBAN_TOOL_OFFLINE 后可读取实时数据。"
            );
        }

        try {
            MovieFeed feed = MovieFeed.live(parseNowPlaying(fetchDocument(cityPageUrl(normalizedCity))));
            feedCache.put(
                    normalizedCity,
                    new TimedValue<>(feed, Instant.now().plus(FEED_TTL))
            );
            return feed;
        } catch (Exception error) {
            if (cached != null) {
                return new MovieFeed(
                        cached.value().movies(),
                        "cache",
                        "豆瓣访问超时，已展示上次成功获取的缓存片单。",
                        cached.value().updatedAt()
                );
            }
            return MovieFeed.demo(
                    DemoData.movies(),
                    "豆瓣暂时无法访问，已切换到离线演示片单。恢复网络后可刷新重试。"
            );
        }
    }

    public Optional<Movie> detail(String cityCode, String id, boolean forceRefresh) {
        if (id == null || !id.matches("\\d+")) {
            return DemoData.findById(id);
        }

        TimedValue<Movie> cached = detailCache.get(id);
        if (!forceRefresh && cached != null && !cached.expired()) {
            return Optional.of(cached.value());
        }

        Optional<Movie> baseMovie = feedMovie(cityCode, id);
        Movie detail;
        try {
            detail = parseMobileDetail(
                    fetchMobileJson(id),
                    id,
                    baseMovie.map(Movie::title).orElse("")
            );
        } catch (Exception mobileError) {
            try {
                detail = parseDetail(fetchDocument(BASE_URL + "/subject/" + id + "/"), id);
            } catch (Exception desktopError) {
                if (cached != null) {
                    return Optional.of(cached.value());
                }
                return baseMovie;
            }
        }

        Movie resolvedDetail = detail;
        Movie merged = baseMovie.map(base -> base.withDetails(resolvedDetail)).orElse(resolvedDetail);
        detailCache.put(id, new TimedValue<>(merged, Instant.now().plus(DETAIL_TTL)));
        return Optional.of(merged);
    }

    private Optional<Movie> feedMovie(String cityCode, String id) {
        return movies(cityCode, false).movies().stream()
                .filter(movie -> id.equals(movie.id()))
                .findFirst();
    }

    private Document fetchDocument(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                                + "Chrome/131.0.0.0 Safari/537.36")
                .header("Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,"
                                + "image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .header("Referer", BASE_URL + "/")
                .GET()
                .build();

        IOException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return Jsoup.parse(response.body(), url);
                }
                if (response.statusCode() == 404) {
                    throw new IOException("豆瓣条目不存在");
                }
                lastError = new IOException("豆瓣返回 HTTP " + response.statusCode());
            } catch (IOException error) {
                lastError = error;
            }

            if (attempt < 2) {
                try {
                    Thread.sleep(650);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
        }
        throw lastError == null ? new IOException("豆瓣请求失败") : lastError;
    }

    private List<Movie> parseNowPlaying(Document document) throws IOException {
        List<Movie> movies = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Elements items = document.select("#nowplaying .list-item, .mod-bd .list-item");

        for (Element item : items) {
            String title = normalize(item.attr("data-title"));
            Element subjectLink = item.selectFirst(".poster a[href*=/subject/], .stitle a[href*=/subject/]");
            String subjectUrl = subjectLink == null ? "" : absoluteUrl(subjectLink.attr("href"));
            String id = extractSubjectId(subjectUrl);

            if (title.isBlank() && subjectLink != null) {
                title = normalize(subjectLink.attr("title"));
                if (title.isBlank()) {
                    title = normalize(subjectLink.text());
                }
            }
            if (id.isBlank() || title.isBlank() || !seen.add(id)) {
                continue;
            }

            Element image = item.selectFirst(".poster img");
            String poster = image == null ? "" : absoluteUrl(image.attr("src"));
            String ticketUrl = "";
            Element ticketLink = item.selectFirst("a[href*=ticket], .ticket-btn");
            if (ticketLink != null && !ticketLink.attr("href").isBlank()) {
                ticketUrl = absoluteUrl(ticketLink.attr("href"));
            }

            movies.add(Movie.fromFeed(
                    id,
                    title,
                    poster,
                    normalizeScore(item.attr("data-score")),
                    normalize(item.attr("data-release")),
                    normalize(item.attr("data-region")),
                    normalize(item.attr("data-duration")),
                    normalize(item.attr("data-director")),
                    abbreviate(normalize(item.attr("data-actors")), 90),
                    "",
                    ticketUrl,
                    subjectUrl
            ));
        }

        if (movies.isEmpty()) {
            throw new IOException("豆瓣页面中未解析到正在热映影片");
        }
        return movies;
    }

    private String fetchMobileJson(String id) throws IOException, InterruptedException {
        String url = "https://m.douban.com/rexxar/api/v2/movie/" + id + "?for_mobile=1";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                                + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Referer", "https://m.douban.com/movie/subject/" + id + "/")
                .GET()
                .build();

        IOException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return response.body();
                }
                lastError = new IOException("豆瓣移动接口返回 HTTP " + response.statusCode());
            } catch (IOException error) {
                lastError = error;
            }
            if (attempt < 2) {
                try {
                    Thread.sleep(450);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
        }
        throw lastError == null ? new IOException("豆瓣移动接口请求失败") : lastError;
    }

    private Movie parseMobileDetail(String json, String id, String expectedTitle) throws IOException {
        String parsedTitle = jsonStringAt(json, "title", true);
        String title = expectedTitle == null || expectedTitle.isBlank() ? parsedTitle : expectedTitle;
        String summary = jsonStringAt(json, "intro", false);
        String poster = jsonNestedString(json, "pic", "large");
        String cardSubtitle = jsonStringAt(json, "card_subtitle", false);
        String releaseDate = firstJsonStringList(json, "pubdate");
        String duration = firstJsonStringList(json, "durations");
        String genres = String.join(" / ", jsonStringList(json, "genres"));
        String directors = jsonObjectNames(json, "directors", 4);
        String actors = jsonObjectNames(json, "actors", 10);

        Matcher ratingMatcher = Pattern.compile(
                "\"rating\"\\s*:\\s*\\{[^{}]*?\"count\"\\s*:\\s*(\\d+)[^{}]*?"
                        + "\"value\"\\s*:\\s*([0-9.]+)",
                Pattern.DOTALL
        ).matcher(json);
        String votes = "";
        String score = "";
        if (ratingMatcher.find()) {
            votes = ratingMatcher.group(1);
            score = normalizeScore(ratingMatcher.group(2));
        }

        if (title.isBlank()) {
            throw new IOException("移动端详情缺少影片标题");
        }
        String year = releaseDate.length() >= 4 ? releaseDate.substring(0, 4) : "";
        return new Movie(
                id,
                title,
                absoluteUrl(poster),
                score,
                votes,
                year,
                "",
                normalize(duration),
                normalize(directors),
                abbreviate(normalize(actors), 120),
                normalize(genres),
                normalize(releaseDate),
                BASE_URL + "/subject/" + id + "/?from=playing_poster",
                BASE_URL + "/subject/" + id + "/?from=playing_poster",
                normalize(summary),
                normalize(cardSubtitle)
        );
    }

    private static String jsonStringAt(String json, String key, boolean useLast) {
        Pattern pattern = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
                Pattern.DOTALL
        );
        Matcher matcher = pattern.matcher(json);
        String value = "";
        while (matcher.find()) {
            value = decodeJsonString(matcher.group(1));
            if (!useLast) {
                return value;
            }
        }
        return value;
    }

    private static String jsonNestedString(String json, String objectKey, String nestedKey) {
        Matcher objectMatcher = Pattern.compile(
                "\"" + Pattern.quote(objectKey) + "\"\\s*:\\s*\\{(.*?)\\}",
                Pattern.DOTALL
        ).matcher(json);
        if (!objectMatcher.find()) {
            return "";
        }
        return jsonStringAt(objectMatcher.group(1), nestedKey, false);
    }

    private static List<String> jsonStringList(String json, String key) {
        Matcher arrayMatcher = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[(.*?)\\]",
                Pattern.DOTALL
        ).matcher(json);
        if (!arrayMatcher.find()) {
            return List.of();
        }
        String arrayBody = arrayMatcher.group(1);
        Matcher stringMatcher = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"").matcher(arrayBody);
        List<String> values = new ArrayList<>();
        while (stringMatcher.find()) {
            values.add(decodeJsonString(stringMatcher.group(1)));
        }
        return values;
    }

    private static String firstJsonStringList(String json, String key) {
        return jsonStringList(json, key).stream().findFirst().orElse("");
    }

    private static String jsonObjectNames(String json, String key, int limit) {
        Matcher arrayMatcher = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[(.*?)\\]",
                Pattern.DOTALL
        ).matcher(json);
        if (!arrayMatcher.find()) {
            return "";
        }
        Matcher nameMatcher = Pattern.compile(
                "\"name\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\""
        ).matcher(arrayMatcher.group(1));
        List<String> names = new ArrayList<>();
        while (nameMatcher.find() && names.size() < limit) {
            names.add(decodeJsonString(nameMatcher.group(1)));
        }
        return String.join(" / ", names);
    }

    private static String decodeJsonString(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character != '\\' || i + 1 >= value.length()) {
                result.append(character);
                continue;
            }
            char escaped = value.charAt(++i);
            switch (escaped) {
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case 'b' -> result.append('\b');
                case 'f' -> result.append('\f');
                case '"' -> result.append('"');
                case '\\' -> result.append('\\');
                case '/' -> result.append('/');
                case 'u' -> {
                    if (i + 4 < value.length()) {
                        String hex = value.substring(i + 1, i + 5);
                        try {
                            result.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                        } catch (NumberFormatException ignored) {
                            result.append("\\u").append(hex);
                            i += 4;
                        }
                    }
                }
                default -> result.append(escaped);
            }
        }
        return result.toString();
    }

    private Movie parseDetail(Document document, String id) {
        String title = firstText(document, "span[property=v:itemreviewed]", "h1");
        String poster = firstAttribute(document, "#mainpic img", "src");
        String score = firstText(document, "strong[property=v:average]", "");
        String votes = firstText(document, "span[property=v:votes]", "");
        String summary = firstText(
                document,
                "span[property=v:summary]",
                "#link-report-intra span[property=v:summary]"
        );
        String releaseDate = firstText(document, "span[property=v:initialReleaseDate]", "");
        String duration = firstText(document, "span[property=v:runtime]", "");
        String genres = joinText(document.select("span[property=v:genre]"), 4);
        String directors = joinText(document.select("a[rel=v:directedBy]"), 4);
        String actors = joinText(document.select("a[rel=v:starring]"), 10);

        Element infoElement = document.selectFirst("#info");
        String info = infoElement == null ? "" : normalize(infoElement.text());
        Map<String, String> fields = parseInfoFields(info);
        String region = firstNonBlank(
                fields.get("制片国家/地区"),
                fields.get("国家/地区")
        );
        if (genres.isBlank()) {
            genres = firstNonBlank(fields.get("类型"), "");
        }
        if (releaseDate.isBlank()) {
            releaseDate = firstNonBlank(fields.get("上映日期"), "");
        }
        if (duration.isBlank()) {
            duration = firstNonBlank(fields.get("片长"), "");
        }
        if (directors.isBlank()) {
            directors = firstNonBlank(fields.get("导演"), "");
        }
        if (actors.isBlank()) {
            actors = firstNonBlank(fields.get("主演"), "");
        }

        String year = releaseDate.length() >= 4 ? releaseDate.substring(0, 4) : "";
        return new Movie(
                id,
                firstNonBlank(title, "豆瓣电影 #" + id),
                absoluteUrl(poster),
                normalizeScore(score),
                normalize(votes),
                year,
                normalize(region),
                normalize(duration),
                normalize(directors),
                abbreviate(normalize(actors), 120),
                normalize(genres),
                normalize(releaseDate),
                "",
                BASE_URL + "/subject/" + id + "/",
                normalize(summary),
                normalize(info)
        );
    }

    private Map<String, String> parseInfoFields(String info) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher matcher = DETAIL_FIELD_PATTERN.matcher(info);
        while (matcher.find()) {
            result.put(matcher.group(1), normalize(matcher.group(2)));
        }
        return result;
    }

    private String cityPageUrl(String cityCode) {
        return BASE_URL + "/cinema/nowplaying/"
                + URLEncoder.encode(normalizeCode(cityCode), StandardCharsets.UTF_8)
                + "/";
    }

    private List<City> defaultCities() {
        return List.of(
                new City("beijing", "北京"),
                new City("shanghai", "上海"),
                new City("guangzhou", "广州"),
                new City("shenzhen", "深圳"),
                new City("chengdu", "成都"),
                new City("hangzhou", "杭州"),
                new City("wuhan", "武汉"),
                new City("nanjing", "南京"),
                new City("xian", "西安"),
                new City("chongqing", "重庆"),
                new City("suzhou", "苏州"),
                new City("changsha", "长沙"),
                new City("tianjin", "天津"),
                new City("qingdao", "青岛"),
                new City("xiamen", "厦门"),
                new City("kunming", "昆明"),
                new City("zhengzhou", "郑州"),
                new City("shenyang", "沈阳"),
                new City("dalian", "大连"),
                new City("fuzhou", "福州"),
                new City("jinan", "济南"),
                new City("hefei", "合肥"),
                new City("changchun", "长春"),
                new City("harbin", "哈尔滨"),
                new City("dongguan", "东莞"),
                new City("foshan", "佛山"),
                new City("ningbo", "宁波"),
                new City("wuxi", "无锡")
        );
    }

    private static String joinText(Elements elements, int limit) {
        return elements.stream()
                .map(Element::text)
                .map(DoubanClient::normalize)
                .filter(value -> !value.isBlank())
                .distinct()
                .limit(limit)
                .reduce((left, right) -> left + " / " + right)
                .orElse("");
    }

    private static String firstText(Document document, String... selectors) {
        for (String selector : selectors) {
            Element element = document.selectFirst(selector);
            if (element != null && !normalize(element.text()).isBlank()) {
                return normalize(element.text());
            }
        }
        return "";
    }

    private static String firstAttribute(Document document, String selector, String attribute) {
        Element element = document.selectFirst(selector);
        return element == null ? "" : element.attr(attribute);
    }

    private static String extractSubjectId(String url) {
        Matcher matcher = SUBJECT_PATTERN.matcher(url);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String normalizeCode(String value) {
        if (value == null) {
            return "beijing";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.matches("[a-z0-9_-]{1,30}") ? normalized : "beijing";
    }

    private static String normalizeScore(String value) {
        String score = normalize(value);
        return score.matches("\\d+(\\.\\d+)?") ? score : "";
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String abbreviate(String value, int maximumLength) {
        if (value == null || value.length() <= maximumLength) {
            return value;
        }
        return value.substring(0, maximumLength).replaceAll("\\s*[/、,，]\\s*$", "") + "…";
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private static String absoluteUrl(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        if (value.startsWith("//")) {
            return "https:" + value;
        }
        if (value.startsWith("/")) {
            return BASE_URL + value;
        }
        return value;
    }

    private record TimedValue<T>(T value, Instant expiresAt) {
        boolean expired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}
