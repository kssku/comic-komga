package org.gotson.komga.interfaces.api.rest

import org.gotson.komga.application.tasks.HIGH_PRIORITY
import org.gotson.komga.application.tasks.TaskEmitter
import org.gotson.komga.domain.model.Media
import org.gotson.komga.domain.model.SearchCondition
import org.gotson.komga.domain.model.SearchContext
import org.gotson.komga.domain.model.SearchOperator
import org.gotson.komga.domain.persistence.BookRepository
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/**
 * CUSTOM FORK 2026-12-11：按媒体状态小批量分析。
 *
 * 为什么需要：`POST /libraries/{id}/analyze` 会分析全库（41 万本、TB 级读盘），
 * 在云盘挂载上被 fork 的 `refuseOversizedBulkAction` 直接拒绝；
 * 而逐本在阅读器里点开又太慢。这里提供「下一批 N 本」的有限批量入口。
 *
 * @param status UNKNOWN / READY / ERROR / UNSUPPORTED
 * @param limit  批大小（1–200，默认 50）
 */
@RestController
@RequestMapping("/api/v1/media-analysis")
class MediaAnalysisController(
  private val bookRepository: BookRepository,
  private val taskEmitter: TaskEmitter,
) {
  @PostMapping("/analyze-batch")
  @PreAuthorize("hasRole('ADMIN')")
  @ResponseStatus(HttpStatus.ACCEPTED)
  fun analyzeBatch(
    @RequestParam status: String,
    @RequestParam(defaultValue = "50") limit: Int,
  ): Map<String, Any> {
    val size = limit.coerceIn(1, 200)
    val mediaStatus =
      runCatching { Media.Status.valueOf(status.uppercase()) }
        .getOrElse { throw org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "未知媒体状态：$status") }
    val books =
      bookRepository
        .findAll(
          SearchCondition.MediaStatus(SearchOperator.Is(mediaStatus)),
          SearchContext.empty(),
          PageRequest.of(0, size),
        ).content
    if (books.isNotEmpty()) taskEmitter.analyzeBook(books, HIGH_PRIORITY, force = true)
    return mapOf("status" to status, "queued" to books.size, "limit" to size)
  }
}
