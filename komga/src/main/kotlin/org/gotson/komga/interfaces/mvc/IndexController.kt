package org.gotson.komga.interfaces.mvc

import jakarta.servlet.ServletContext
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping

@Controller
class IndexController(
  servletContext: ServletContext,
) {
  private val baseUrl: String = "${servletContext.contextPath}/"

  // 2026-12-15：经典 UI（komga-webui）已移除，next-ui 是唯一前端。
  @GetMapping("/")
  fun index(
    model: Model,
  ): String {
    model.addAttribute("baseUrl", baseUrl)
    return "index-next"
  }

  // CUSTOM FORK: next-ui 的文件式路由页面 /download（下载模块）。
  // next-ui 是 SPA，深链需要服务端回退到同一个入口模板；否则刷新就是 404。
  @GetMapping("/download")
  fun indexDownload(model: Model): String {
    model.addAttribute("baseUrl", baseUrl)
    return "index-next"
  }

  @GetMapping(value = ["/next", "/next/**"])
  fun indexNext(model: Model): String {
    model.addAttribute("baseUrl", baseUrl)
    return "index-next"
  }
}
