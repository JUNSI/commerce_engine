package com.deepcommerce.platform.error;

import lombok.Getter;

@Getter
public class DcException extends RuntimeException {
    private final DcErrorCode errorCode;
    private final boolean retryable;

    public DcException(DcErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.retryable = false;
    }

    public DcException(DcErrorCode errorCode, boolean retryable) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.retryable = retryable;
    }

    public DcException(DcErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = errorCode;
        this.retryable = false;
    }
}
