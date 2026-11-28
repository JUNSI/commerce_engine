package com.deepcommerce.common.web.config;

import com.deepcommerce.common.web.interceptor.IdempotencyKeyInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebCommonConfig implements WebMvcConfigurer {

    @Bean
    public IdempotencyKeyInterceptor idempotencyKeyInterceptor() {
        return new IdempotencyKeyInterceptor();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(idempotencyKeyInterceptor())
                .addPathPatterns("/api/**");
    }
}
