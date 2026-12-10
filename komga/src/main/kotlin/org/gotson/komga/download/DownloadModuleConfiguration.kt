package org.gotson.komga.download

import org.gotson.komga.download.wnacg.WnacgAuth
import org.gotson.komga.download.wnacg.WnacgClient
import org.gotson.komga.download.jm.JmClient
import org.gotson.komga.download.jm.JmSource
import org.gotson.komga.download.pica.PicaSource
import org.gotson.komga.download.wnacg.WnacgSource
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 下载模块装配（M1：wnacg 原生实现）。
 *
 * 与 mangrab 版本最大的区别：这里是 Komga 进程内的真模块，
 * 不再通过 HTTP 调外部下载器；后续的队列/落盘/CBZ 也会建在这层之上。
 */
@Configuration
class DownloadModuleConfiguration(
  @param:Value("\${komga.download.wnacg.app-bases:api.wnacgapp1.date,api.wnfun2.site,api.wnfun3.site,api.wnfun2.buzz,s1.crestmetric.com}")
  private val appBasesRaw: String,
  @param:Value("\${komga.download.wnacg.app-key:${WnacgAuth.DEFAULT_APP_KEY}}")
  private val appKey: String,
  @param:Value("\${komga.download.wnacg.device-id:komga-downloader}")
  private val deviceId: String,
) {
  private fun bases(): List<String> =
    appBasesRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }

  @Bean
  fun wnacgClient(): WnacgClient = WnacgClient(bases(), WnacgAuth(appKey, deviceId))

  @Bean
  fun wnacgSource(
    client: WnacgClient,
    // @Value 必须在这里注入：WnacgSource 是手工 new 的，类里的 @Value 不生效
    @Value("\${komga.download.wnacg.pages-proxy:http://192.168.31.154:8899/wnacg/pages?aid=}")
    pagesProxy: String,
  ): WnacgSource = WnacgSource(client, pagesProxy)

  @Bean
  fun downloadSources(
    wnacg: WnacgSource,
    jm: JmSource,
    pica: PicaSource,
  ): DownloadSources = DownloadSources(listOf(wnacg, jm, pica))
}

/** 源站注册表：供控制器与后续队列使用 */
class DownloadSources(
  val sources: List<DownloadSource>,
) {
  fun byId(id: String): DownloadSource? = sources.firstOrNull { it.id == id }
}
