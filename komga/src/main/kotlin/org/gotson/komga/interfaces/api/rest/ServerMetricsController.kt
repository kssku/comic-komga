package org.gotson.komga.interfaces.api.rest

import org.gotson.komga.interfaces.scheduler.ServerMetricsService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * CUSTOM FORK 2026-12-11：服务器性能指标（ADMIN）。
 *
 * 返回：当前值 + 1 小时趋势（15s 一个点，内存环形缓冲），不落库。
 */
@RestController
@RequestMapping("/api/v1/server/metrics")
class ServerMetricsController(
  private val metrics: ServerMetricsService,
) {
  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  fun metrics(): Map<String, Any?> = metrics.snapshot()
}
