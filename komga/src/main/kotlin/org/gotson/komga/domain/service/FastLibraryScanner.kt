package org.gotson.komga.domain.service

import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

private val nameDiffLogger = KotlinLogging.logger {}

/**
 * CUSTOM FORK: 按「名字」做增量扫描。
 *
 * 背景：Komga 上游每次扫描都用 Files.walkFileTree 对**每个文件** stat 一次。
 * 本地磁盘上 stat 是纳秒级，这个设计没问题；但我们的库在 CloudDrive2 的 FUSE
 * 挂载上（154 经 NFS 访问），一次 stat 要 4–55 ms：
 *
 *     150,000 文件 x 18 ms = 45 分钟（串行，实测更久）
 *
 * 而 readdir 只需要 1.7 秒（find 全树的实测值）。本类只 readdir 拿文件名，
 * 与数据库里已有的 (id, url) 比对，产出「新增」与「消失」两份清单；只有新增的
 * 那几个文件需要 stat（由 FileSystemScanner.scanFile 在构造 Book 时完成）。
 *
 * 限制：只处理 LRR 的 oneshots 布局 (<root>/<oneshotDir>/<bucket>/<file>.cbz)。
 * 其他布局返回 null，调用方回退到全量扫描。
 */
class FastLibraryScanner {
  data class Plan(
    val newPaths: List<Path>,
    val goneBookIds: List<String>,
    val diskCount: Int,
    val dbCount: Int,
  )

  fun planOneshots(
    root: Path,
    oneshotDir: String,
    dbIdByUrl: Map<String, String>,
    extensions: Set<String>,
    scope: Path? = null,
  ): Plan? {
    val base = root.resolve(oneshotDir)
    if (!Files.isDirectory(base)) return null

    val diskPaths = mutableListOf<Path>()
    if (scope != null) {
      // 作用域扫描：只 readdir 这一个目录（一个桶，几千个文件）。
      // dbIdByUrl 已由调用方裁剪到同一作用域，所以这里的 gone 判定是安全的。
      Files.newDirectoryStream(scope).use { files ->
        for (file in files) {
          if (Files.isRegularFile(file) && file.extension.lowercase() in extensions) diskPaths.add(file)
        }
      }
    } else {
      Files.newDirectoryStream(base).use { buckets ->
        for (bucket in buckets) {
          // 目录数量很少（本库 9 个），这一次 stat 值得付。
          if (!Files.isDirectory(bucket)) continue
          Files.newDirectoryStream(bucket).use { files ->
            for (file in files) {
              // 关键：这里**不** stat。扩展名是纯字符串判断。
              if (file.extension.lowercase() in extensions) diskPaths.add(file)
            }
          }
        }
      }
    }

    val diskUrls = HashSet<String>(diskPaths.size * 2)
    diskPaths.forEach { diskUrls.add(fileUrl(it).toString()) }

    val newPaths = diskPaths.filter { fileUrl(it).toString() !in dbIdByUrl }
    val goneIds = dbIdByUrl.filterKeys { it !in diskUrls }.values.toList()

    nameDiffLogger.info {
      "Name-diff scan: disk=${diskPaths.size} db=${dbIdByUrl.size} new=${newPaths.size} gone=${goneIds.size}"
    }
    return Plan(newPaths, goneIds, diskPaths.size, dbIdByUrl.size)
  }

  /** 与 FileSystemScanner 里的实现一致：不触发额外 stat。 */
  private fun fileUrl(path: Path): URL = URI("file", "", path.toAbsolutePath().toString(), null).toURL()

  /**
   * CUSTOM FORK (2026-11-27): series 布局的 readdir-only 扫描。
   *
   * 布局：`<root>/<seriesDir>/<bucket>/<seriesId>/<file>.cbz`
   * 返回与 [planOneshots] 相同形状的 [Plan]：新增文件与已消失的 book id。
   *
   * 为什么需要它：`planOneshots` 只认 oneshots 布局，`series` 布局以前只能走全量
   * 扫描（13 万文件逐个 stat，在 115 的 FUSE 上要小时级）。这里只 readdir：
   * bucket 数很少、每个 bucket 下是 seriesId 目录、每个目录下是卷文件，
   * 全程不 stat 任何归档，实测可以到秒级。
   *
   * scope 语义：可以传 bucket 目录、seriesId 目录，或某个归档文件（取其父目录）。
   * 传 null 时扫整棵 series 树。
   */
  fun planSeries(
    root: Path,
    seriesDir: String,
    dbIdByUrl: Map<String, String>,
    extensions: Set<String>,
    scope: Path? = null,
  ): Plan? {
    val base = root.resolve(seriesDir)
    if (!Files.isDirectory(base)) return null

    val diskPaths = mutableListOf<Path>()
    fun collectSeriesDir(seriesPath: Path) {
      if (!Files.isDirectory(seriesPath)) return
      Files.newDirectoryStream(seriesPath).use { files ->
        for (file in files) {
          if (Files.isRegularFile(file) && file.extension.lowercase() in extensions) diskPaths.add(file)
        }
      }
    }

    if (scope != null) {
      // 作用域：文件 → 其父目录；seriesId 目录 → 直接读；bucket 目录 → 读它下面的 seriesId 目录。
      val target = if (Files.isDirectory(scope)) scope else scope.parent ?: return null
      if (!target.startsWith(base)) return null
      if (target.parent == base) {
        Files.newDirectoryStream(target).use { children ->
          for (child in children) if (Files.isDirectory(child)) collectSeriesDir(child)
        }
      } else {
        collectSeriesDir(target)
      }
    } else {
      Files.newDirectoryStream(base).use { buckets ->
        for (bucket in buckets) {
          if (!Files.isDirectory(bucket)) continue
          Files.newDirectoryStream(bucket).use { seriesDirs ->
            for (seriesPath in seriesDirs) {
              if (Files.isDirectory(seriesPath)) collectSeriesDir(seriesPath)
            }
          }
        }
      }
    }

    val diskUrls = HashSet<String>(diskPaths.size * 2)
    diskPaths.forEach { diskUrls.add(fileUrl(it).toString()) }

    val newPaths = diskPaths.filter { fileUrl(it).toString() !in dbIdByUrl }
    val goneIds = dbIdByUrl.filterKeys { it !in diskUrls }.values.toList()

    nameDiffLogger.info {
      "Name-diff series scan: disk=${diskPaths.size} db=${dbIdByUrl.size} new=${newPaths.size} gone=${goneIds.size}"
    }
    return Plan(newPaths, goneIds, diskPaths.size, dbIdByUrl.size)
  }
}