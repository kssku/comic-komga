<template>
  <v-list-group value="Download">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage({ description: 'fork.download.menu', defaultMessage: '下载', id: 'fork.download.menu' })"
        prepend-icon="i-mdi:download"
      />
    </template>

    <v-list-item
      to="/download/search"
      :title="$formatMessage({ description: 'fork.download.search', defaultMessage: '搜索下载', id: 'fork.download.search' })"
    />
    <v-list-item
      to="/download/queue"
      :title="$formatMessage({ description: 'fork.download.queue', defaultMessage: '下载队列', id: 'fork.download.queue' })"
    />
    <v-list-item
      to="/download/settings"
      :title="$formatMessage({ description: 'fork.download.settings', defaultMessage: '运行参数', id: 'fork.download.settings' })"
    />
  </v-list-group>
</template>
