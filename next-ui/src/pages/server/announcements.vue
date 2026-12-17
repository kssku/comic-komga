<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.nav.announcements)"
      :subtitle="$formatMessage(fork.server.announcementsSubtitle)"
      icon="i-mdi:bullhorn-outline"
    />
    <v-skeleton-loader
      v-if="isPending"
      type="heading, text, paragraph@3"
    />

    <EmptyStateNetworkError v-else-if="error" />

    <template v-else-if="announcements">
      <EmptyState
        v-if="!announcements.items.length"
        icon="i-mdi:bullhorn-outline"
        :title="$formatMessage({ description: 'Announcements: empty title', defaultMessage: '暂无系统公告', id: 'fork.server.announcements.empty.title' })"
        :text="$formatMessage({ description: 'Announcements: empty text', defaultMessage: '当前没有公告。', id: 'fork.server.announcements.empty.text' })"
      />
      <div
        v-for="(item, index) in announcements.items"
        :key="index"
      >
        <AnnouncementCard
          class="mb-4"
          :item="item"
          @mark-read="markRead"
        />

        <!--  Bottom spacing for the FAB  -->
        <div
          v-if="index == announcements.items.length - 1"
          class="mb-16"
        />
      </div>

      <v-fab
        :active="unreadCount > 0"
        location="bottom right"
        app
        icon
        size="x-large"
        class="ms-n5"
        @click="markAllRead()"
      >
        <!--  Workaround for https://github.com/vuetifyjs/vuetify/issues/21439  -->
        <v-btn
          v-ktooltip:start="$formatMessage(markAllReadMessage)"
          color="success"
          size="x-large"
          icon="i-mdi:check-all"
          :aria-label="$formatMessage(markAllReadMessage)"
        />
      </v-fab>
    </template>
  </v-container>
</template>

<script lang="ts" setup>
import { useAnnouncements, useMarkAnnouncementsRead } from '@/colada/announcements'
import EmptyStateNetworkError from '@/components/EmptyStateNetworkError.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { defineMessage } from 'vue-intl'

const { data: announcements, error, unreadCount, isPending } = useAnnouncements()

const { mutate: markAnnouncementsRead } = useMarkAnnouncementsRead()

function markAllRead() {
  const ids = announcements.value?.items.map((x) => x.id)
  if (ids) markAnnouncementsRead(ids)
}

function markRead(id: string) {
  markAnnouncementsRead([id])
}

const markAllReadMessage = defineMessage({
  description: 'Announcements view: mark all as read button tooltip',
  defaultMessage: 'Mark all as read',
  id: 'da/wb0',
})
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
