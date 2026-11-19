package com.example.banking.config;

import com.example.banking.security.JwtTokenValidator;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final JwtTokenValidator jwtTokenValidator;

    public WebConfig(JwtTokenValidator jwtTokenValidator) {
        this.jwtTokenValidator = jwtTokenValidator;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RequestHeadersInterceptor(jwtTokenValidator))
                .addPathPatterns("/**")
                .excludePathPatterns("/error");
    }
}
