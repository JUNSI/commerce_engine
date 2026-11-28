package com.deepcommerce.common.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PageResult<T> {

    private List<T> data;
    private long total;
    private int page;
    private int size;
    private Boolean hasNext;

    public static <T> PageResult<T> of(org.springframework.data.domain.Page<T> page) {
        return PageResult.<T>builder()
                .data(page.getContent())
                .total(page.getTotalElements())
                .page(page.getNumber())
                .size(page.getSize())
                .hasNext(page.hasNext())
                .build();
    }
}
