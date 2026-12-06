package org.gotson.komga.interfaces.api.rest

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletOutputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpServletResponseWrapper
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.io.PrintWriter

/**
 * 往 SPA 首页注入「下载」入口脚本。
 *
 * 前端 index.html 每次构建都会被 webuiCopyIndex 从 dist 重新生成，直接改文件留不住，
 * 所以在响应里插一行 <script>：只处理 `/` 与 `/index.html` 的 HTML 响应。
 */
@Component
class DownloadNavFilter : OncePerRequestFilter() {
  override fun shouldNotFilter(request: HttpServletRequest): Boolean {
    if (request.method != "GET") return true
    val path = request.requestURI
    return path != "/" && path != "/index.html"
  }

  override fun doFilterInternal(
    request: HttpServletRequest,
    response: HttpServletResponse,
    filterChain: FilterChain,
  ) {
    val buffer = ByteArrayOutputStream()

    val capturing =
      object : HttpServletResponseWrapper(response) {
        override fun getOutputStream(): ServletOutputStream =
          object : ServletOutputStream() {
            override fun write(b: Int) = buffer.write(b)

            override fun write(b: ByteArray, off: Int, len: Int) = buffer.write(b, off, len)

            override fun isReady() = true

            override fun setWriteListener(listener: jakarta.servlet.WriteListener?) = Unit
          }

        override fun getWriter(): PrintWriter = PrintWriter(OutputStreamWriter(buffer, Charsets.UTF_8))
      }

    filterChain.doFilter(request, capturing)

    var body = buffer.toByteArray()
    val contentType = response.contentType ?: ""
    if (contentType.contains("text/html", ignoreCase = true)) {
      val html = String(body, Charsets.UTF_8)
      if (!html.contains("/download/nav.js")) {
        body =
          html
            .replace("</body>", "<script src=\"/download/nav.js\" defer></script></body>")
            .toByteArray(Charsets.UTF_8)
      }
    }
    response.setContentLength(body.size)
    response.outputStream.write(body)
    response.outputStream.flush()
  }
}
