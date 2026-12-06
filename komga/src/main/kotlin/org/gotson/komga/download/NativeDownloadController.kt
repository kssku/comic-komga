package org.gotson.komga.download

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 原生下载接口（M1）：不经过 mangrab，直接在 Komga 进程内取源站数据。
 *
 * 路径带 `native` 前缀，便于和还在用代理的旧接口并存一段时间；
 * 等搜索/下载/队列都移植完，再把 /api/v1/download/ 下的接口整体切过来。
 */
@RestController
@RequestMapping("/api/v1/download/native")
class NativeDownloadController(
  private val sources: DownloadSources,
) {
  @GetMapping("/sources")
  fun sources(): List<DownloadSourceInfo> =
    sources.sources.map {
      DownloadSourceInfo(id = it.id, displayName = it.displayName, isCurrent = false, hasPublishPage = false)
    }

  @GetMapping("/search/{sourceId}")
  fun search(
    @PathVariable sourceId: String,
    @RequestParam keyword: String,
    @RequestParam(defaultValue = "1") page: Int,
  ): Map<String, Any?> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.search(keyword, page)
  }

  @GetMapping("/detail/{sourceId}/{comicId}")
  fun detail(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
  ): Map<String, Any?> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.detail(comicId)
  }

  @GetMapping("/chapters/{sourceId}/{seriesId}")
  fun chapters(
    @PathVariable sourceId: String,
    @PathVariable seriesId: String,
  ): List<DownloadChapter> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.chapters(seriesId)
  }

  @GetMapping("/pages/{sourceId}/{comicId}")
  fun pages(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
    @RequestParam(required = false) chapterId: String?,
  ): List<String> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.pages(comicId, chapterId)
  }
}
