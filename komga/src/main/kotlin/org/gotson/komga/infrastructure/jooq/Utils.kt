package org.gotson.komga.infrastructure.jooq

import com.fasterxml.jackson.databind.ObjectMapper
import org.gotson.komga.domain.model.AllowExclude
import org.gotson.komga.domain.model.ContentRestrictions
import org.gotson.komga.domain.model.MediaExtension
import org.gotson.komga.infrastructure.datasource.SqliteUdfDataSource
import org.gotson.komga.jooq.main.Tables
import org.jooq.Condition
import org.jooq.Field
import org.jooq.SortField
import org.jooq.impl.DSL
import org.springframework.data.domain.Sort
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 当前主库方言标记。SQLite 分支保留原有的自定义 collation/UDF；
 * PostgreSQL 分支把这些「SQLite 才有的排序语义」降级成普通字段，
 * 否则生成的 SQL 里会带 `collate UNICODE1` 之类 PG 不认识的东西。
 *
 * P-B（Komga 主库 → PostgreSQL）用：先在 DataSourcesConfiguration 里置位。
 */
object JooqDialect {
  @Volatile
  var isPostgres: Boolean = false
}

// PG 用 ICU nondeterministic collation `ci`（V20261215020000 创建），对应 SQLite 的 NOCASE；
// 之前 PG 分支直接返回 this，排序/等值比较会退化成大小写敏感。
fun Field<String>.noCase() = if (JooqDialect.isPostgres) this.collate("ci") else this.collate("NOCASE")

/**
 * Warning: SQLite doesn't use collations with LIKE
 */
fun Field<String>.unicode1() = if (JooqDialect.isPostgres) this else this.collate(SqliteUdfDataSource.COLLATION_UNICODE_1)

fun Field<String>.unicode3() = if (JooqDialect.isPostgres) this else this.collate(SqliteUdfDataSource.COLLATION_UNICODE_3)

// PG 有 contrib 的 unaccent()，语义最接近；没有扩展时由部署方负责 CREATE EXTENSION。
// 但 unaccent 是 STABLE，不能进表达式索引；IMMUTABLE 包装函数 immutable_unaccent 由迁移
// V20261215060000 创建，用于 pg_trgm GIN 索引（Contains 搜索从全表扫描降到索引扫描）。
fun Field<String>.udfStripAccents() =
  if (JooqDialect.isPostgres) DSL.function("immutable_unaccent", String::class.java, this)
  else DSL.function(SqliteUdfDataSource.UDF_STRIP_ACCENTS, String::class.java, this)

fun Sort.toOrderBy(sorts: Map<String, Field<out Any>>): List<SortField<out Any>> =
  this.mapNotNull {
    it.toSortField(sorts)
  }

fun Sort.Order.toSortField(sorts: Map<String, Field<out Any>>): SortField<out Any>? {
  val f = sorts[property] ?: return null
  return if (isAscending) f.asc() else f.desc()
}

fun Field<String>.sortByValues(
  values: List<String>,
  asc: Boolean = true,
): Field<Int> {
  var c = DSL.choose(this).`when`("dummy dsl", Int.MAX_VALUE)
  val multiplier = if (asc) 1 else -1
  values.forEachIndexed { index, value -> c = c.`when`(value, index * multiplier) }
  return c.otherwise(Int.MAX_VALUE)
}

fun Field<String>.inOrNoCondition(list: Collection<String>?): Condition =
  when {
    list == null -> DSL.noCondition()
    list.isEmpty() -> DSL.falseCondition()
    else -> this.`in`(list)
  }

fun ContentRestrictions.toCondition(): Condition {
  val ageAllowed =
    if (ageRestriction?.restriction == AllowExclude.ALLOW_ONLY) {
      Tables.SERIES_METADATA.AGE_RATING.isNotNull
        .and(Tables.SERIES_METADATA.AGE_RATING.lessOrEqual(ageRestriction.age))
    } else {
      DSL.noCondition()
    }

  val labelAllowed =
    if (labelsAllow.isNotEmpty())
      Tables.SERIES_METADATA.SERIES_ID.`in`(
        DSL
          .select(Tables.SERIES_METADATA_SHARING.SERIES_ID)
          .from(Tables.SERIES_METADATA_SHARING)
          .where(Tables.SERIES_METADATA_SHARING.LABEL.`in`(labelsAllow)),
      )
    else
      DSL.noCondition()

  val ageDenied =
    if (ageRestriction?.restriction == AllowExclude.EXCLUDE)
      Tables.SERIES_METADATA.AGE_RATING.isNull
        .or(Tables.SERIES_METADATA.AGE_RATING.lessThan(ageRestriction.age))
    else
      DSL.noCondition()

  val labelDenied =
    if (labelsExclude.isNotEmpty())
      Tables.SERIES_METADATA.SERIES_ID.notIn(
        DSL
          .select(Tables.SERIES_METADATA_SHARING.SERIES_ID)
          .from(Tables.SERIES_METADATA_SHARING)
          .where(Tables.SERIES_METADATA_SHARING.LABEL.`in`(labelsExclude)),
      )
    else
      DSL.noCondition()

  return ageAllowed
    .or(labelAllowed)
    .and(ageDenied.and(labelDenied))
}

fun ObjectMapper.serializeJsonGz(obj: Any): ByteArray? =
  try {
    ByteArrayOutputStream().use { baos ->
      GZIPOutputStream(baos).use { gz ->
        this.writeValue(gz, obj)
        baos.toByteArray()
      }
    }
  } catch (e: Exception) {
    null
  }

inline fun <reified T> ObjectMapper.deserializeJsonGz(gzJson: ByteArray?): T? {
  if (gzJson == null) return null
  return try {
    GZIPInputStream(gzJson.inputStream()).use { gz ->
      this.readValue(gz, T::class.java) as T
    }
  } catch (e: Exception) {
    null
  }
}

fun ObjectMapper.deserializeMediaExtension(
  extensionClass: String?,
  extensionBlob: ByteArray?,
): MediaExtension? {
  if (extensionClass == null || extensionBlob == null) return null
  return try {
    GZIPInputStream(extensionBlob.inputStream()).use { gz ->
      this.readValue(gz, Class.forName(extensionClass)) as MediaExtension
    }
  } catch (e: Exception) {
    null
  }
}

fun rlbAlias(readListId: String) = Tables.READLIST_BOOK.`as`("RLB_$readListId")

fun csAlias(collectionId: String) = Tables.COLLECTION_SERIES.`as`("CS_$collectionId")
