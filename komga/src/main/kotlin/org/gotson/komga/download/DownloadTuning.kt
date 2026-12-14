package org.gotson.komga.download

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicInteger

/**
 * CUSTOM FORK 2026-12-11：可热修改的下载参数。
 *
 * 之前图片并发（`komga.download.concurrency`）和队列工作线程数
 * （`komga.download.queue-workers`）都是构造期注入的 val，想调只能改命令行 + 重启。
 * 现在改成运行时原子值，通过 `/api/v1/download/native/tuning` 读写，改完立即生效。
 */
@Component
class DownloadTuning(
  @param:Value("\${komga.download.concurrency:2}") initialImages: Int = 2,
  @param:Value("\${komga.download.queue-workers:2}") initialWorkers: Int = 2,
  // CUSTOM FORK 2026-12-14：pica 的 1 req/s 是**每 IP**，单槽跑不满；
  // 2 路 ≈ 1.2 req/s，仍在礼貌范围内。
  @param:Value("\${komga.download.pica.workers:2}") val picaWorkers: Int = 2,
) {
  /** 每本书内部同时下载几张图 */
  val images = AtomicInteger(initialImages.coerceIn(1, 64))

  /** 同时跑几个下载任务（真正的任务线程数上限，见 maxWorkers） */
  val workers = AtomicInteger(initialWorkers.coerceIn(1, 24))

  /** 线程池上限：线程一次建好，靠 workers 门控闲置，才能热扩容 */
  val maxWorkers = 24

  /** CUSTOM FORK 2026-12-13：启动配置的默认值（「恢复默认」用它，而不是写死的常量） */
  val defaultImages = initialImages.coerceIn(1, 64)
  val defaultWorkers = initialWorkers.coerceIn(1, 24)
}
