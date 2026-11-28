package com.deepcommerce.platform.dto;

import lombok.Value;
import java.util.List;

@Value
public class PageDto<T> {
    List<T> content;
    int page;
    int size;
    long total;
    boolean hasNext;

    public static <T> PageDto<T> of(List<T> content, int page, int size, long total) {
        return new PageDto<>(content, page, size, total, (long) (page + 1) * size < total);
    }
}
