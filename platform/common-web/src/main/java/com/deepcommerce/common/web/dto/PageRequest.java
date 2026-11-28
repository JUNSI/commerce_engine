package com.deepcommerce.common.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class PageRequest {

    @Min(0)
    private int page = 0;

    @Min(1)
    @Max(200)
    private int size = 20;

    private String sort;

    public org.springframework.data.domain.PageRequest toSpringPageRequest() {
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            if (parts.length == 2) {
                org.springframework.data.domain.Sort.Direction direction =
                        "desc".equalsIgnoreCase(parts[1])
                                ? org.springframework.data.domain.Sort.Direction.DESC
                                : org.springframework.data.domain.Sort.Direction.ASC;
                return org.springframework.data.domain.PageRequest.of(page, size, direction, parts[0]);
            }
        }
        return org.springframework.data.domain.PageRequest.of(page, size);
    }
}
