package com.fiftythree.challenges.config;

import com.fiftythree.challenges.security.CallerInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

  private final CallerInterceptor callerInterceptor;

  public WebConfig(CallerInterceptor callerInterceptor) {
    this.callerInterceptor = callerInterceptor;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(callerInterceptor).addPathPatterns("/api/**");
  }
}
