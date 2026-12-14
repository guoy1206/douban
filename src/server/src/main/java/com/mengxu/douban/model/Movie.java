package com.mengxu.douban.model;

import com.mengxu.douban.Json;
import java.util.ArrayList;
import java.util.List;

public record Movie(
        String id,
        String title,
        String poster,
        String score,
        String votes,
        String year,
        String region,
        String duration,
        String director,
        String actors,
        String genres,
        String releaseDate,
        String ticketUrl,
        String subjectUrl,
        String summary,
        String info
) {
    public static Movie fromFeed(
            String id,
            String title,
            String poster,
            String score,
            String year,
            String region,
            String duration,
            String director,
            String actors,
            String genres,
            String ticketUrl,
            String subjectUrl
    ) {
        return new Movie(
                id, title, poster, score, null, year, region, duration, director, actors,
                genres, null, ticketUrl, subjectUrl, null, null
        );
    }

    public Movie withDetails(Movie detail) {
        return new Movie(
                firstNonBlank(detail.id, id),
                firstNonBlank(detail.title, title),
                firstNonBlank(detail.poster, poster),
                firstNonBlank(detail.score, score),
                firstNonBlank(detail.votes, votes),
                firstNonBlank(detail.year, year),
                firstNonBlank(detail.region, region),
                firstNonBlank(detail.duration, duration),
                firstNonBlank(detail.director, director),
                firstNonBlank(detail.actors, actors),
                firstNonBlank(detail.genres, genres),
                firstNonBlank(detail.releaseDate, releaseDate),
                firstNonBlank(detail.ticketUrl, ticketUrl),
                firstNonBlank(detail.subjectUrl, subjectUrl),
                firstNonBlank(detail.summary, summary),
                firstNonBlank(detail.info, info)
        );
    }

    public String toJson() {
        List<String> fields = new ArrayList<>();
        add(fields, "id", id);
        add(fields, "title", title);
        add(fields, "poster", poster);
        add(fields, "score", score);
        add(fields, "votes", votes);
        add(fields, "year", year);
        add(fields, "region", region);
        add(fields, "duration", duration);
        add(fields, "director", director);
        add(fields, "actors", actors);
        add(fields, "genres", genres);
        add(fields, "releaseDate", releaseDate);
        add(fields, "ticketUrl", ticketUrl);
        add(fields, "subjectUrl", subjectUrl);
        add(fields, "summary", summary);
        add(fields, "info", info);
        return "{" + String.join(",", fields) + "}";
    }

    private static void add(List<String> fields, String name, String value) {
        if (value != null && !value.isBlank()) {
            fields.add(Json.quote(name) + ":" + Json.quote(value));
        }
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
