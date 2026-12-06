package org.gotson.komga.infrastructure.jooq

import org.jooq.DSLContext
import org.jooq.ExecuteListenerProvider
import org.jooq.SQLDialect
import org.jooq.TransactionProvider
import org.jooq.impl.DataSourceConnectionProvider
import org.jooq.impl.DefaultConfiguration
import org.jooq.impl.DefaultDSLContext
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy
import javax.sql.DataSource

// taken from https://github.com/spring-projects/spring-boot/blob/v3.1.4/spring-boot-project/spring-boot-autoconfigure/src/main/java/org/springframework/boot/autoconfigure/jooq/JooqAutoConfiguration.java
// as advised in https://docs.spring.io/spring-boot/docs/3.1.4/reference/htmlsingle/#howto.data-access.configure-jooq-with-multiple-datasources
@Configuration
class KomgaJooqConfiguration(
  private val komgaProperties: org.gotson.komga.infrastructure.configuration.KomgaProperties,
) {
  @Bean("dslContextRW")
  @Primary
  fun mainDslContextRW(
    dataSource: DataSource,
    transactionProvider: ObjectProvider<TransactionProvider?>,
    executeListenerProviders: ObjectProvider<ExecuteListenerProvider?>,
  ): DSLContext =
    createDslContext(
      dataSource,
      transactionProvider,
      executeListenerProviders,
      if (JooqDialect.isPostgres) SQLDialect.POSTGRES else SQLDialect.SQLITE,
    )

  @Bean("dslContextRO")
  fun mainDslContextRO(
    @Qualifier("sqliteDataSourceRO") dataSource: DataSource,
    transactionProvider: ObjectProvider<TransactionProvider?>,
    executeListenerProviders: ObjectProvider<ExecuteListenerProvider?>,
  ): DSLContext =
    createDslContext(
      dataSource,
      transactionProvider,
      executeListenerProviders,
      if (JooqDialect.isPostgres) SQLDialect.POSTGRES else SQLDialect.SQLITE,
    )

  @Bean("tasksDslContextRW")
  fun tasksDslContextRW(
    @Qualifier("tasksDataSourceRW") dataSource: DataSource,
    transactionProvider: ObjectProvider<TransactionProvider?>,
    executeListenerProviders: ObjectProvider<ExecuteListenerProvider?>,
  ): DSLContext =
    createDslContext(
      dataSource,
      transactionProvider,
      executeListenerProviders,
      if (komgaProperties.tasksDb.isPostgres()) SQLDialect.POSTGRES else SQLDialect.SQLITE,
    )

  @Bean("tasksDslContextRO")
  fun tasksDslContextRO(
    @Qualifier("tasksDataSourceRO") dataSource: DataSource,
    transactionProvider: ObjectProvider<TransactionProvider?>,
    executeListenerProviders: ObjectProvider<ExecuteListenerProvider?>,
  ): DSLContext =
    createDslContext(
      dataSource,
      transactionProvider,
      executeListenerProviders,
      if (komgaProperties.tasksDb.isPostgres()) SQLDialect.POSTGRES else SQLDialect.SQLITE,
    )

  private fun createDslContext(
    dataSource: DataSource,
    transactionProvider: ObjectProvider<TransactionProvider?>,
    executeListenerProviders: ObjectProvider<ExecuteListenerProvider?>,
    dialect: SQLDialect,
  ) = DefaultDSLContext(
    DefaultConfiguration().also { configuration ->
      // P-B：主库切 PG 时必须换方言，否则参数按 SQLite 规则绑定
      // （时间戳会被当字符串发送，PG 报 timestamp < character varying）
      configuration.set(dialect)
      configuration.set(DataSourceConnectionProvider(TransactionAwareDataSourceProxy(dataSource)))
      transactionProvider.ifAvailable { newTransactionProvider: TransactionProvider? -> configuration.set(newTransactionProvider) }
      configuration.set(*executeListenerProviders.orderedStream().toList().toTypedArray())
    },
  )
}
