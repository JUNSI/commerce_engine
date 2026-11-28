package com.deepcommerce.adminbff.infrastructure.config;

import com.deepcommerce.adminbff.infrastructure.security.AuthInterceptor;
import com.deepcommerce.adminbff.infrastructure.security.PermissionInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/admin/api/v1/**")
                .excludePathPatterns("/admin/api/v1/health");

        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/admin/api/v1/**")
                .excludePathPatterns("/admin/api/v1/health");
    }
}
