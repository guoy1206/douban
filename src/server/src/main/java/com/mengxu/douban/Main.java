package com.mengxu.douban;

import com.mengxu.douban.model.City;
import com.mengxu.douban.model.Movie;
import com.mengxu.douban.model.MovieFeed;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class Main {
    private static final String VERSION = "1.0.0";
    private static final Instant STARTED_AT = Instant.now();
    private static final AtomicLong REQUEST_COUNT = new AtomicLong();
    private final DoubanClient doubanClient = new DoubanClient();

    public static void main(String[] args) throws IOException {
        int port = readPort();
        Main application = new Main();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api", application::handleApi);
        server.createContext("/", application::handleStatic);
        server.setExecutor(Executors.newFixedThreadPool(8, runnable -> {
            Thread thread = new Thread(runnable, "douban-tool-http");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        System.out.printf(
                "Douban Now Playing server %s started at http://127.0.0.1:%d%n",
                VERSION,
                port
        );
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        addCommonHeaders(exchange);
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, error("请求方法不支持"));
            return;
        }

        REQUEST_COUNT.incrementAndGet();
        String path = exchange.getRequestURI().getPath();
        Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
        String city = query.getOrDefault("city", "beijing");
        boolean refresh = "1".equals(query.get("refresh"));

        try {
            if ("/api/health".equals(path)) {
                sendJson(exchange, 200, healthJson());
                return;
            }
            if ("/api/cities".equals(path)) {
                List<City> cities = doubanClient.cities();
                sendJson(
                        exchange,
                        200,
                        "{\"cities\":" + Json.array(cities, City::toJson) + "}"
                );
                return;
            }
            if ("/api/movies".equals(path)) {
                MovieFeed feed = doubanClient.movies(city, refresh);
                sendJson(exchange, 200, feedJson(city, feed));
                return;
            }
            if (path.startsWith("/api/movies/")) {
                String id = path.substring("/api/movies/".length());
                Optional<Movie> movie = doubanClient.detail(city, id, refresh);
                if (movie.isPresent()) {
                    sendJson(exchange, 200, movie.get().toJson());
                } else {
                    sendJson(exchange, 404, error("未找到对应影片"));
                }
                return;
            }
            sendJson(exchange, 404, error("接口不存在"));
        } catch (Exception error) {
            error.printStackTrace(System.err);
            sendJson(exchange, 500, error("服务暂时不可用，请稍后重试"));
        }
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        addCommonHeaders(exchange);
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }

        String requestPath = exchange.getRequestURI().getPath();
        String resourcePath = sanitizeResourcePath(requestPath);
        InputStream input = Main.class.getClassLoader().getResourceAsStream(resourcePath);
        if (input == null && !resourcePath.contains(".")) {
            resourcePath = "static/index.html";
            input = Main.class.getClassLoader().getResourceAsStream(resourcePath);
        }

        if (input == null) {
            byte[] body = "Not Found".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
            return;
        }

        try (InputStream stream = input) {
            byte[] body = stream.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", contentType(resourcePath));
            exchange.getResponseHeaders().set(
                    "Cache-Control",
                    resourcePath.equals("static/index.html") || resourcePath.endsWith(".html")
                            ? "no-cache"
                            : "public, max-age=31536000, immutable"
            );
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        } finally {
            exchange.close();
        }
    }

    private String feedJson(String city, MovieFeed feed) {
        String cityName = doubanClient.cityName(city).orElse("当前城市");
        return "{"
                + "\"city\":" + Json.quote(city) + ","
                + "\"cityName\":" + Json.quote(cityName) + ","
                + "\"movies\":" + Json.array(feed.movies(), Movie::toJson) + ","
                + "\"source\":" + Json.quote(feed.source()) + ","
                + "\"message\":" + Json.quote(feed.message()) + ","
                + "\"updatedAt\":" + Json.quote(feed.updatedAt().toString())
                + "}";
    }

    private String healthJson() {
        long uptime = Math.max(0, Instant.now().getEpochSecond() - STARTED_AT.getEpochSecond());
        return "{"
                + "\"status\":\"ok\","
                + "\"version\":" + Json.quote(VERSION) + ","
                + "\"uptimeSeconds\":" + uptime + ","
                + "\"requestCount\":" + REQUEST_COUNT.get()
                + "}";
    }

    private static String sanitizeResourcePath(String path) {
        String cleaned = path == null || path.isBlank() || "/".equals(path) ? "index.html" : path;
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.contains("..") || cleaned.contains("\\")) {
            return "__invalid__";
        }
        return "static/" + cleaned;
    }

    private static String contentType(String path) {
        if (path.endsWith(".html")) return "text/html; charset=utf-8";
        if (path.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (path.endsWith(".css")) return "text/css; charset=utf-8";
        if (path.endsWith(".svg")) return "image/svg+xml";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
        if (path.endsWith(".webp")) return "image/webp";
        if (path.endsWith(".woff2")) return "font/woff2";
        if (path.endsWith(".json")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }

    private static void addCommonHeaders(HttpExchange exchange) {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type, Accept");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set(
                "Content-Security-Policy",
                "default-src 'self'; img-src 'self' https: data:; "
                        + "style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-eval'; "
                        + "connect-src 'self' http://127.0.0.1:*"
        );
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String error(String message) {
        return "{\"message\":" + Json.quote(message) + "}";
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> result = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return result;
        }
        for (String pair : rawQuery.split("&")) {
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length > 1
                    ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                    : "";
            result.put(key, value);
        }
        return result;
    }

    private static int readPort() {
        String configured = System.getenv("DOUBAN_TOOL_PORT");
        if (configured == null || configured.isBlank()) {
            return 17861;
        }
        try {
            int port = Integer.parseInt(configured);
            return port > 0 && port < 65536 ? port : 17861;
        } catch (NumberFormatException ignored) {
            return 17861;
        }
    }
}
