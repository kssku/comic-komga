<template>
  <v-list-item
    to="/pipeline"
    :title="$formatMessage({ description: 'Drawer: pipeline overview', defaultMessage: '流水线总览', id: 'fork.pipeline.menu' })"
    prepend-icon="i-mdi:pipe"
  />
</template>
