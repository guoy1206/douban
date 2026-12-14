package com.mengxu.douban.model;

import com.mengxu.douban.Json;

public record City(String code, String name) {
    public String toJson() {
        return "{\"code\":" + Json.quote(code) + ",\"name\":" + Json.quote(name) + "}";
    }
}
