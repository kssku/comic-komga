package org.gotson.komga.download

import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * CUSTOM FORK 2026-12-12：把 CD2 的 gRPC-web 能力包成 Komga 自己的接口，前后端统一调用。
 *
 * - GET  /api/v1/download/native/cd2/uploads        上传队列概览
 * - POST /api/v1/download/native/cd2/uploads/pause  暂停全部上传
 * - POST /api/v1/download/native/cd2/uploads/resume 恢复全部上传
 * - GET  /api/v1/download/native/cd2/config         读云 API 配置（上传线程等）
 * - POST /api/v1/download/native/cd2/config?uploadThreads=4  改上传线程（其余字段原样保留）
 */
@RestController
@RequestMapping("/api/v1/download/native/cd2")
class Cd2Controller(
  private val cd2: Cd2Client,
  @param:Value("\${komga.download.cd2.cloud-name:115open}")
  private val cloudName: String,
  @param:Value("\${komga.download.cd2.user-name:102556410}")
  private val userName: String,
) {
  @GetMapping("/uploads")
  fun uploads(): Cd2Client.UploadSummary = cd2.uploadSummary()

  @PostMapping("/uploads/pause")
  fun pause() {
    cd2.pauseAll()
  }

  @PostMapping("/uploads/resume")
  fun resume() {
    cd2.resumeAll()
  }

  @GetMapping("/config")
  fun config(): Cd2Client.CloudConfig = cd2.cloudConfig(cloudName, userName)

  @PostMapping("/config")
  fun setConfig(
    @RequestParam uploadThreads: Int,
  ): Cd2Client.CloudConfig {
    require(uploadThreads in 1..16) { "uploadThreads 必须在 1..16" }
    return cd2.setUploadThreads(cloudName, userName, uploadThreads)
  }
}
