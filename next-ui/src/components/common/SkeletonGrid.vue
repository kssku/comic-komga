<template>
  <v-container fluid>
    <v-row density="comfortable">
      <v-col
        v-for="n in count"
        :key="n"
        :cols="cols"
      >
        <v-skeleton-loader type="image" />
      </v-col>
    </v-row>
  </v-container>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    count?: number
    cols?: number | string
  }>(),
  { count: 20, cols: 4 },
)
</script>
