package com.straycat.config;

import com.straycat.interceptor.AuthInterceptor;
import com.straycat.interceptor.RoleInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    @Value("${file.upload-path:./uploads}")
    private String uploadPath;

    private final AuthInterceptor authInterceptor;

    private final RoleInterceptor roleInterceptor;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations("file:" + uploadPath + "/");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/user/login",
                        "/user/login/password",
                        "/user/register",
                        "/share/link",
                        "/campaign/detail",
                        // 首页热点点击记数：POST 但免登（GET 本就由 AuthInterceptor 匿名放行，无需重复加）
                        "/home/content/*/click",
                        // 首页「识别流浪猫」：游客可用、不留痕，图片只内存转发
                        "/recognize/public/**",
                        // C 路线「外观品种推测」：独立入口，游客可用、不留痕，与花纹识别并行
                        "/breed/public/**",
                        "/xpay/notify",
                        "/uploads/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/doc.html",
                        "/webjars/**",
                        "/actuator/**"
                );

        // 顺序要紧：RoleInterceptor 依赖 AuthInterceptor 放进来的 userId
        registry.addInterceptor(roleInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/uploads/**");
    }
}
