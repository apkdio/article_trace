package com.articleTraceBack.config;

import com.articleTraceBack.Utils.TokenCheck;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
// 配置拦截器的使用
public class WebConfig implements WebMvcConfigurer {
    private final TokenCheck tokenCheck;

    public WebConfig(TokenCheck tokenCheck) {
        this.tokenCheck = tokenCheck;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(tokenCheck)
                // 公开接口（登录/注册/站点开关等）由 @AllowAnonymous 标注，这里只排除非 Controller 的错误分发路径
                .excludePathPatterns("/error");
    }
}
