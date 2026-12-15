package org.gotson.komga.infrastructure.search

import io.github.oshai.kotlinlogging.KotlinLogging
import org.apache.lucene.document.Document
import org.apache.lucene.index.Term
import org.gotson.komga.domain.model.DomainEvent
import org.gotson.komga.domain.model.ReadList
import org.gotson.komga.domain.model.SearchContext
import org.gotson.komga.domain.model.SeriesCollection
import org.gotson.komga.domain.persistence.ReadListRepository
import org.gotson.komga.domain.persistence.SeriesCollectionRepository
import org.gotson.komga.interfaces.api.persistence.BookDtoRepository
import org.gotson.komga.interfaces.api.persistence.SeriesDtoRepository
import org.gotson.komga.interfaces.api.rest.dto.BookDto
import org.gotson.komga.interfaces.api.rest.dto.SeriesDto
import org.springframework.context.event.EventListener
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Component
import kotlin.math.ceil
import kotlin.time.measureTime

private val logger = KotlinLogging.logger {}
private const val INDEX_VERSION = 8

@Component
class SearchIndexLifecycle(
  private val collectionRepository: SeriesCollectionRepository,
  private val readListRepository: ReadListRepository,
  private val bookDtoRepository: BookDtoRepository,
  private val seriesDtoRepository: SeriesDtoRepository,
  private val luceneHelper: LuceneHelper,
) {
  fun upgradeIndex() {
    luceneHelper.upgradeIndex()
    luceneHelper.setIndexVersion(INDEX_VERSION)
  }

  // 2026-12-15：多库/多任务会并发触发 RebuildIndex（每次 ScanLibrary 结束都会发一个）。
  // 两个重建同时写 Lucene 既重复又可能互相破坏；一次只跑一个，后来的直接跳过（在跑的会覆盖全部实体）。
  private val rebuildLock = java.util.concurrent.locks.ReentrantLock()

  fun rebuildIndex(entities: Set<LuceneEntity>? = null) {
    if (!rebuildLock.tryLock()) {
      logger.info { "Rebuild index already in progress, skip: ${entities?.map { it.type } ?: "all"}" }
      return
    }
    try {
    val targetEntities = entities ?: LuceneEntity.entries.toSet()

    logger.info { "Rebuild index for: ${targetEntities.map { it.type }}" }

    targetEntities.forEach {
      when (it) {
        LuceneEntity.Book -> rebuildIndex(it, { p: Pageable -> bookDtoRepository.findAll(p) }, { e: BookDto -> e.bookToDocument() })
        LuceneEntity.Series -> rebuildIndex(it, { p: Pageable -> seriesDtoRepository.findAll(p) }, { e: SeriesDto -> e.toDocument() })
        LuceneEntity.Collection -> rebuildIndex(it, { p: Pageable -> collectionRepository.findAll(SearchContext.empty(), p) }, { e: SeriesCollection -> e.toDocument() })
        LuceneEntity.ReadList -> rebuildIndex(it, { p: Pageable -> readListRepository.findAll(SearchContext.empty(), p) }, { e: ReadList -> e.toDocument() })
      }
    }

    luceneHelper.setIndexVersion(INDEX_VERSION)
    } finally {
      rebuildLock.unlock()
    }
  }

  private fun <T> rebuildIndex(
    entity: LuceneEntity,
    provider: (Pageable) -> Page<out T>,
    toDoc: (T) -> Document?,
  ) {
    logger.info { "Rebuilding index for ${entity.name}" }

    val count = provider(Pageable.ofSize(1)).totalElements
    val batchSize = 5_000
    val pages = ceil(count.toDouble() / batchSize).toInt()
    logger.info { "Number of entities: $count" }

    measureTime {
      luceneHelper.deleteDocuments(Term(LuceneEntity.TYPE, entity.type))

      (0 until pages).forEach { page ->
        logger.info { "Processing page ${page + 1} of $pages ($batchSize elements)" }
        val entityDocs =
          provider(PageRequest.of(page, batchSize))
            .content
            .mapNotNull { toDoc(it) }
        luceneHelper.addDocuments(entityDocs)
      }
    }.also { duration ->
      logger.info { "Wrote ${entity.name} index in $duration" }
    }
  }

  // CUSTOM FORK: during a bulk scan every added series/book publishes an event, and indexing
  // each one (plus loading its DTO) dominates the scan. Suspend live indexing and rebuild
  // the index once when the scan finishes.
  @Volatile
  private var indexingSuspended = false

  fun suspendIndexing() {
    indexingSuspended = true
  }

  fun resumeIndexing() {
    indexingSuspended = false
  }

  @EventListener
  fun consumeEvents(event: DomainEvent) {
    if (indexingSuspended) return
    when (event) {
      is DomainEvent.SeriesAdded -> seriesDtoRepository.findByIdOrNull(event.series.id, "unused")?.toDocument()?.let { addEntity(it) }
      is DomainEvent.SeriesUpdated -> seriesDtoRepository.findByIdOrNull(event.series.id, "unused")?.toDocument()?.let { updateEntity(LuceneEntity.Series, event.series.id, it) }
      is DomainEvent.SeriesDeleted -> deleteEntity(LuceneEntity.Series, event.series.id)

      is DomainEvent.BookAdded -> bookDtoRepository.findByIdOrNull(event.book.id, "unused")?.bookToDocument()?.let { addEntity(it) }
      is DomainEvent.BookUpdated -> bookDtoRepository.findByIdOrNull(event.book.id, "unused")?.bookToDocument()?.let { updateEntity(LuceneEntity.Book, event.book.id, it) }
      is DomainEvent.BookDeleted -> deleteEntity(LuceneEntity.Book, event.book.id)

      is DomainEvent.ReadListAdded -> readListRepository.findByIdOrNull(event.readList.id, SearchContext.empty())?.toDocument()?.let { addEntity(it) }
      is DomainEvent.ReadListUpdated -> readListRepository.findByIdOrNull(event.readList.id, SearchContext.empty())?.toDocument()?.let { updateEntity(LuceneEntity.ReadList, event.readList.id, it) }
      is DomainEvent.ReadListDeleted -> deleteEntity(LuceneEntity.ReadList, event.readList.id)

      is DomainEvent.CollectionAdded -> collectionRepository.findByIdOrNull(event.collection.id, SearchContext.empty())?.toDocument()?.let { addEntity(it) }
      is DomainEvent.CollectionUpdated -> collectionRepository.findByIdOrNull(event.collection.id, SearchContext.empty())?.toDocument()?.let { updateEntity(LuceneEntity.Collection, event.collection.id, it) }
      is DomainEvent.CollectionDeleted -> deleteEntity(LuceneEntity.Collection, event.collection.id)

      else -> Unit
    }
  }

  private fun BookDto.bookToDocument(): Document =
    if (this.oneshot) {
      seriesDtoRepository.findByIdOrNull(seriesId, "unused")!!.oneshotDocument(toDocument())
    } else {
      this.toDocument()
    }

  private fun addEntity(doc: Document) {
    luceneHelper.addDocument(doc)
  }

  private fun updateEntity(
    entity: LuceneEntity,
    entityId: String,
    newDoc: Document,
  ) {
    luceneHelper.updateDocument(Term(entity.id, entityId), newDoc)
  }

  private fun deleteEntity(
    entity: LuceneEntity,
    entityId: String,
  ) {
    luceneHelper.deleteDocuments(Term(entity.id, entityId))
  }
}
