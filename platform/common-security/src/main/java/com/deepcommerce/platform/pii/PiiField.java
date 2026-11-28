package com.deepcommerce.platform.pii;

import java.lang.annotation.*;

@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface PiiField {
    PiiLevel level() default PiiLevel.L3;
}
