package org.gotson.komga.download

/**
 * 非错误跳过：作品/章节在源站不存在或已下架（ID 缺号）。
 * 队列遇到它直接删掉任务记录，不记 Failed、不计入失败统计。
 */
class SkipDownloadException(
  message: String,
) : RuntimeException(message)
