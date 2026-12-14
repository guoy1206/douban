package com.mengxu.douban.model;

import java.time.Instant;
import java.util.List;

public record MovieFeed(
        List<Movie> movies,
        String source,
        String message,
        Instant updatedAt
) {
    public static MovieFeed live(List<Movie> movies) {
        return new MovieFeed(movies, "live", null, Instant.now());
    }

    public static MovieFeed demo(List<Movie> movies, String message) {
        return new MovieFeed(movies, "demo", message, Instant.now());
    }
}
