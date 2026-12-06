package org.gotson.komga.interfaces.api.rest

import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * 下载页的静态资源映射。
 *
 * 不能放进 resources/public：构建时 webuiCopyDist（Sync）会用前端 dist 整个覆盖该目录，
 * 我们加的页面会被删掉。这里单独放 classpath:/download-page/ 并显式映射。
 */
@Configuration
class DownloadPageConfiguration : WebMvcConfigurer {
  override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
    registry
      .addResourceHandler("/download/**")
      .addResourceLocations("classpath:/download-page/")
  }
}
