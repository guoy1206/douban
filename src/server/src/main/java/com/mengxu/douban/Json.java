package com.mengxu.douban;

import java.util.Collection;
import java.util.Iterator;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class Json {
    private Json() {
    }

    public static String quote(String value) {
        if (value == null) {
            return "null";
        }

        StringBuilder out = new StringBuilder(value.length() + 16);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (character < 0x20) {
                        out.append(String.format("\\u%04x", (int) character));
                    } else {
                        out.append(character);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    public static <T> String array(Collection<T> values, Function<T, String> serializer) {
        if (values == null) {
            return "[]";
        }

        Iterator<T> iterator = values.iterator();
        return iteratorToArray(iterator, serializer);
    }

    public static String stringArray(Collection<String> values) {
        return array(values, Json::quote);
    }

    private static <T> String iteratorToArray(Iterator<T> iterator, Function<T, String> serializer) {
        return iteratorToStream(iterator)
                .map(serializer)
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static <T> java.util.stream.Stream<T> iteratorToStream(Iterator<T> iterator) {
        Iterable<T> iterable = () -> iterator;
        return java.util.stream.StreamSupport.stream(iterable.spliterator(), false);
    }
}
