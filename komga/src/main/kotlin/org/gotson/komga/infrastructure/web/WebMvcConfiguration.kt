package org.gotson.komga.infrastructure.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.mvc.WebContentInterceptor
import java.util.concurrent.TimeUnit

@Configuration
class WebMvcConfiguration : WebMvcConfigurer {
  override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
    if (!registry.hasMappingForPattern("/webjars/**")) {
      registry
        .addResourceHandler("/webjars/**")
        .addResourceLocations("classpath:/META-INF/resources/webjars/")
    }

    if (!registry.hasMappingForPattern("/swagger-ui.html**")) {
      registry
        .addResourceHandler("/swagger-ui.html**")
        .addResourceLocations("classpath:/META-INF/resources/")
    }

    registry
      .addResourceHandler(
        "/index.html",
        "/index-next.html",
        "/index-classic.html",
        "/favicon.ico",
        "/favicon-16x16.png",
        "/favicon-32x32.png",
        "/apple-touch-icon.png",
        "/android-chrome-192x192.png",
        "/android-chrome-512x512.png",
        "maskable_icon.png",
        "maskable_icon_x192.png",
        "maskable_icon_x512.png",
        "/manifest.json",
        "/layers.css",
      ).addResourceLocations("classpath:public/")
      .setCacheControl(CacheControl.noStore())

    listOf("css", "fonts", "img", "js", "assets")
      .forEach {
        registry
          .addResourceHandler("/$it/**")
          .addResourceLocations("classpath:public/$it/")
          .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic())
      }
  }

  override fun addInterceptors(registry: InterceptorRegistry) {
    registry.addInterceptor(
      WebContentInterceptor().apply {
        // CUSTOM FORK: 归档页面不可变，页面图片允许缓存 1 小时（放在 /api/** 之前，优先匹配）。
        addCacheMapping(
          CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate(),
          "/api/v1/books/*/pages/*",
          "/api/v1/books/*/pages/*/thumbnail",
          // 2026-12-15：封面/缩略图内容寻址（前端带 ?v= 破缓存），给 1 小时私有缓存，避免滚动反复拉
          "/api/v1/books/*/thumbnail",
          "/api/v1/series/*/thumbnail",
          "/api/v1/collections/*/thumbnail",
          "/api/v1/readlists/*/thumbnail",
        )
        addCacheMapping(
          cachePrivate,
          "/api/**",
          "/opds/**",
        )
      },
    )

    // 2026-12-15：WebContentInterceptor 的 cache mapping 用无序 Map，通用 /api/** 会盖掉上面的具体规则，
    // 所以单独注册一个更靠后的拦截器，给内容寻址的缩略图强制写 1h 私有缓存。
    registry
      .addInterceptor(
        object : HandlerInterceptor {
          override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "max-age=3600, private")
            return true
          }
        },
      ).addPathPatterns(
        "/api/v1/books/*/thumbnail",
        "/api/v1/series/*/thumbnail",
        "/api/v1/collections/*/thumbnail",
        "/api/v1/readlists/*/thumbnail",
      )
  }

  override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
    resolvers.add(AuthorsHandlerMethodArgumentResolver())
    resolvers.add(DelimitedPairHandlerMethodArgumentResolver())
  }
}
