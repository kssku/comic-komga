<template>
  <div
    v-if="state !== 'idle'"
    class="status-strip"
  >
    <v-progress-linear
      v-if="state === 'loading'"
      indeterminate
      color="primary"
      height="2"
    />
    <v-alert
      v-else-if="state === 'error'"
      type="error"
      variant="tonal"
      density="compact"
      class="ma-0"
    >
      {{ message }}
      <template
        v-if="retry"
        #append
      >
        <v-btn
          size="small"
          variant="text"
          @click="retry"
        >
          {{ retryLabel }}
        </v-btn>
      </template>
    </v-alert>
    <v-alert
      v-else-if="state === 'stale'"
      type="warning"
      variant="tonal"
      density="compact"
      class="ma-0"
    >
      {{ message }}
    </v-alert>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    state: 'idle' | 'loading' | 'error' | 'stale'
    message?: string
    retry?: () => void
    retryLabel?: string
  }>(),
  { retryLabel: '重试' },
)
</script>
