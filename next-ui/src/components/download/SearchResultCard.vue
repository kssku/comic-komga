<template>
<v-card
  variant="outlined"
  class="h-100 d-flex flex-column doc-card"
  :class="{ 'doc-card--picked': batchMode && picked }"
  @click="batchMode && emit('toggle', doc)"
>
  <div class="cover-wrap">
    <img
      v-if="!broken"
      :src="cover"
      class="cover"
      loading="lazy"
      decoding="async"
      alt=""
      @error="broken = true"
    />
    <div v-else class="cover cover--empty">
      <v-icon icon="i-mdi:image-off" size="28" />
    </div>
    <v-checkbox-btn
      v-if="batchMode"
      :model-value="picked"
      class="pick-box"
      color="primary"
      hide-details
      density="compact"
      @click.stop="emit('toggle', doc)"
    />
    <v-chip
      v-if="doc.downloaded || doc.queued"
      size="x-small"
      :color="doc.downloaded ? 'success' : 'info'"
      variant="flat"
      class="state-badge"
    >
      {{
        doc.downloaded
          ? $formatMessage(fork.download.downloaded)
          : $formatMessage(fork.download.enqueued)
      }}
    </v-chip>
  </div>
  <v-card-text class="pa-2 flex-grow-0">
    <div class="doc-name text-body-2">{{ doc.name }}</div>
    <div class="text-caption text-medium-emphasis text-truncate">
      <v-chip
        size="x-small"
        :color="doc.chinese ? 'primary' : undefined"
        :variant="doc.chinese ? 'flat' : 'tonal'"
        class="mr-1"
      >
        {{ doc.chinese ? $formatMessage(fork.download.chinese) : $formatMessage(fork.download.raw) }}
      </v-chip>
      {{ doc.category }}<span v-if="doc.pages"> · {{ doc.pages }}</span>
    </div>
  </v-card-text>
  <v-card-actions v-if="!batchMode" class="pa-2 pt-0">
    <v-btn
      block
      size="small"
      :color="doc.queued || doc.downloaded ? undefined : 'primary'"
      :variant="doc.queued || doc.downloaded ? 'tonal' : 'flat'"
      :disabled="doc.queued || doc.downloaded"
      @click="emit('enqueue', doc)"
    >
      {{
        doc.downloaded
          ? $formatMessage(fork.download.downloaded)
          : doc.queued
            ? $formatMessage(fork.download.enqueued)
            : doc.isSeries
              ? $formatMessage(fork.download.downloadSeries)
              : $formatMessage(fork.download.download)
      }}
    </v-btn>
  </v-card-actions>
</v-card>
</template>