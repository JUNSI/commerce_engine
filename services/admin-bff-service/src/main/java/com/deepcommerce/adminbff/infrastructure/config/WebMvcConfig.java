package com.deepcommerce.adminbff.infrastructure.config;

import com.deepcommerce.adminbff.infrastructure.security.AuthInterceptor;
import com.deepcommerce.adminbff.infrastructure.security.PermissionInterceptor;
import com.deepcommerce.adminbff.infrastructure.security.WorkspaceBoundaryInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;
    private final WorkspaceBoundaryInterceptor workspaceBoundaryInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/admin/api/v1/**")
                .excludePathPatterns("/admin/api/v1/health", "/admin/api/v1/auth/login", "/admin/api/v1/auth/refresh");

        registry.addInterceptor(workspaceBoundaryInterceptor)
                .addPathPatterns("/admin/api/v1/**")
                .excludePathPatterns("/admin/api/v1/health", "/admin/api/v1/auth/login", "/admin/api/v1/auth/refresh");

        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/admin/api/v1/**")
                .excludePathPatterns("/admin/api/v1/health", "/admin/api/v1/auth/login", "/admin/api/v1/auth/refresh");
    }
}
