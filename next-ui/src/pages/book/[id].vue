<template>
  <v-app-bar>
    <template #prepend>
      <NavigationBreadcrumbs />
    </template>

    <template #append>
      <!-- The relevant navigation will be displayed depending on browsing context -->
      <BookNavigation :book-id="bookId" />
    </template>
  </v-app-bar>

  <v-container
    fluid
    class="pa-0 pa-sm-4"
  >
    <div
      v-if="isPending"
      class="pa-4 pa-sm-0"
    >
      <v-row>
        <v-col cols="3">
          <v-skeleton-loader type="image" />
        </v-col>
        <v-col>
          <v-skeleton-loader type="article" />
        </v-col>
      </v-row>
      <v-row>
        <v-col>
          <v-skeleton-loader type="table-heading@5" />
        </v-col>
      </v-row>
    </div>

    <EmptyStateNetworkError v-else-if="error" />

    <template v-else-if="book">
      <BookView :book="book" />
    </template>
  </v-container>
</template>

<script lang="ts" setup>
import { useQuery } from '@pinia/colada'
import { bookDetailQuery } from '@/colada/books'
import EmptyStateNetworkError from '@/components/EmptyStateNetworkError.vue'
import BookView from '../../components/book/view/BookView.vue'
import { useBrowsingContextFromRouteQuery } from '@/composables/browsingContext'
import { popBrowsingContext, pushBrowsingContext } from '@/functions/browsing-context'

const route = useRoute('/book/[id]')
const bookId = computed(() => route.params.id)

const {
  data: book,
  error,
  isPending,
} = useQuery(() => ({
  ...bookDetailQuery({ bookId: bookId.value }),
}))

// 统一系列模型：book 永远从属于系列，浏览上下文里补上父系列
const { context } = useBrowsingContextFromRouteQuery()
watch(
  [context, book],
  ([ctx, b]) => {
    if (ctx && b) {
      const { top } = popBrowsingContext(ctx)
      if (top?.type === 'libraryView') {
        context.value = pushBrowsingContext(ctx, { type: 'series', id: b.seriesId })
      }
    }
  },
  {
    immediate: true,
    deep: true,
  },
)
</script>

<route lang="yaml">
meta:
  requiresRole: USER
</route>
