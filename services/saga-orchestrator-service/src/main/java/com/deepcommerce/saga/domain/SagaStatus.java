package com.deepcommerce.saga.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum SagaStatus {
    PENDING("待执行"),
    IN_PROGRESS("执行中"),
    PAUSED("已暂停"),
    COMPLETED("已完成"),
    COMPENSATING("补偿中"),
    COMPENSATED("已补偿"),
    FALLBACK("已降级"),
    FAILED("失败");

    private final String displayName;
}
