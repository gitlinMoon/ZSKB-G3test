package com.ruoyi.web.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.HandlerInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** 质控附件统一经业务下载接口鉴权，禁止静态目录和通用下载入口绕过。 */
@Configuration
public class QcAttachmentWebConfig implements WebMvcConfigurer
{
    @Override
    public void addInterceptors(InterceptorRegistry registry)
    {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            {
                String path = request.getServletPath();
                String resource = "/common/download/resource".equals(path) ? request.getParameter("resource") : path;
                if (resource != null)
                {
                    String relative = resource.replace('\\', '/');
                    if (relative.startsWith("/profile/")) { relative = relative.substring(9); }
                    while (relative.startsWith("/")) { relative = relative.substring(1); }
                    try
                    {
                        String normalized = java.nio.file.Path.of(relative).normalize().toString().replace('\\', '/');
                        if (normalized.equalsIgnoreCase("qc") || normalized.toLowerCase(java.util.Locale.ROOT).startsWith("qc/"))
                        { response.setStatus(404); return false; }
                    }
                    catch (java.nio.file.InvalidPathException e) { response.setStatus(400); return false; }
                }
                return true;
            }
        }).addPathPatterns("/profile/**", "/common/download/resource");
    }
}
