package org.gotson.komga.infrastructure.datasource

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.gotson.komga.infrastructure.configuration.KomgaProperties
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.jdbc.DataSourceBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.session.jdbc.config.annotation.SpringSessionDataSource
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import javax.sql.DataSource

/** PG 主库连接池下限：Flyway 启动期会同时占用多条 */
private const val POSTGRES_MIN_POOL = 4

@Configuration
class DataSourcesConfiguration(
  private val komgaProperties: KomgaProperties,
) {
  private val isPostgres: Boolean = !komgaProperties.database.url.isNullOrBlank()

  init {
    // Utils 里那些 SQLite 专用的 collate()/UDF 助手要靠这个标记降级
    org.gotson.komga.infrastructure.jooq.JooqDialect.isPostgres = isPostgres
  }

  /** P-B 实验：外部 PostgreSQL 的主库连接池 */
  private fun buildPostgres(
    poolName: String,
    props: KomgaProperties.Database,
    minPool: Int = POSTGRES_MIN_POOL,
  ): HikariDataSource =
    HikariDataSource(
      HikariConfig().apply {
        this.poolName = poolName
        driverClassName = "org.postgresql.Driver"
        jdbcUrl = props.url
        username = props.username
        password = props.password
        // Flyway 初始化时需要并发拿连接（迁移 + 元数据），池子至少 3 条；
        // SQLite 那边 pool=1 是为写串行化，PG 不需要
        maximumPoolSize = (props.poolSize ?: props.maxPoolSize).coerceAtLeast(minPool)
        // 2026-12-17：连接被借走超过 2 分钟就打印借用堆栈，定位偶发主库连接池耗尽
        leakDetectionThreshold = 120_000
      },
    )

  @Bean("sqliteDataSourceRW")
  @Primary
  fun sqliteDataSourceRW(): DataSource =
    if (isPostgres) buildPostgres("PostgresMainPoolRW", komgaProperties.database)
    else
    buildDataSource("SqliteMainPoolRW", SqliteUdfDataSource::class.java, komgaProperties.database)
      .apply {
        // force pool size to 1 if the pool is only used for writes
        if (komgaProperties.database.shouldSeparateReadFromWrites()) this.maximumPoolSize = 1
      }

  @Bean("sqliteDataSourceRO")
  fun sqliteDataSourceRO(): DataSource =
    if (isPostgres) sqliteDataSourceRW()
    else if (komgaProperties.database.shouldSeparateReadFromWrites())
      buildDataSource("SqliteMainPoolRO", SqliteUdfDataSource::class.java, komgaProperties.database)
    else
      sqliteDataSourceRW()

  @Bean("tasksDataSourceRW")
  fun tasksDataSourceRW(): DataSource =
    if (komgaProperties.tasksDb.isPostgres()) buildPostgres("PostgresTasksPoolRW", komgaProperties.tasksDb, 2)
    else
    buildDataSource("SqliteTasksPoolRW", SQLiteDataSource::class.java, komgaProperties.tasksDb)
      .apply {
        // pool size is always 1:
        // - if there's only 1 pool for read and writes, size should be 1
        // - if there's a separate read pool, the write pool size should be 1
        this.maximumPoolSize = 1
      }

  @Bean("tasksDataSourceRO")
  fun tasksDataSourceRO(): DataSource =
    if (komgaProperties.tasksDb.isPostgres()) tasksDataSourceRW()
    else if (komgaProperties.tasksDb.shouldSeparateReadFromWrites())
      buildDataSource("SqliteTasksPoolRO", SQLiteDataSource::class.java, komgaProperties.tasksDb)
    else
      tasksDataSourceRW()

  @ConditionalOnProperty(
    value = ["komga.jdbc-session-enabled"],
    havingValue = "true",
    matchIfMissing = false,
  )
  @Bean("sessionsDataSource")
  @SpringSessionDataSource
  fun sessionsDataSource(): DataSource =
    if (komgaProperties.sessionsDb.isPostgres()) buildPostgres("PostgresSessionsPool", komgaProperties.sessionsDb, 2)
    else buildDataSource("SqliteSessionsPool", SQLiteDataSource::class.java, komgaProperties.sessionsDb)

  private fun buildDataSource(
    poolName: String,
    dataSourceClass: Class<out SQLiteDataSource>,
    databaseProps: KomgaProperties.Database,
  ): HikariDataSource {
    val extraPragmas =
      databaseProps.pragmas.let {
        if (it.isEmpty()) {
          ""
        } else {
          (if (databaseProps.file.contains("?")) "&" else "?") + it.map { (key, value) -> "$key=$value" }.joinToString(separator = "&")
        }
      }

    val dataSource =
      DataSourceBuilder
        .create()
        .driverClassName("org.sqlite.JDBC")
        .url("jdbc:sqlite:${databaseProps.file}$extraPragmas")
        .type(dataSourceClass)
        .build()

    with(dataSource) {
      setEnforceForeignKeys(true)
      setGetGeneratedKeys(false)
    }
    with(databaseProps) {
      journalMode?.let { dataSource.setJournalMode(it.name) }
      busyTimeout?.let { dataSource.config.busyTimeout = it.toMillis().toInt() }
    }

    val poolSize =
      if (databaseProps.isMemory())
        1
      else if (databaseProps.poolSize != null)
        databaseProps.poolSize!!
      else
        Runtime.getRuntime().availableProcessors().coerceAtMost(databaseProps.maxPoolSize)

    return HikariDataSource(
      HikariConfig().apply {
        this.dataSource = dataSource
        this.poolName = poolName
        this.maximumPoolSize = poolSize
      },
    )
  }

  fun KomgaProperties.Database.isMemory() = file.contains(":memory:") || file.contains("mode=memory")

  fun KomgaProperties.Database.shouldSeparateReadFromWrites(): Boolean = !isMemory() && journalMode == SQLiteConfig.JournalMode.WAL
}
