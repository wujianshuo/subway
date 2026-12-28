package cn.metro2.toilet.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.File;

/**
 * 静态资源：优先使用外置 frontend 目录（独立部署包形态），不存在则回退到 classpath（开发形态）。
 */
@Configuration
public class StaticResourceConfig implements WebMvcConfigurer {

    private final String externalDir;

    public StaticResourceConfig(@Value("${app.static-dir:}") String externalDir) {
        this.externalDir = externalDir == null ? "" : externalDir.trim();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location;
        File dir = new File(externalDir);
        if (!externalDir.isEmpty() && dir.isDirectory()) {
            location = "file:" + dir.getAbsolutePath().replace('\\', '/') + "/";
        } else {
            location = "classpath:/static/";
        }
        registry.addResourceHandler("/**").addResourceLocations(location);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/index.html");
    }
}