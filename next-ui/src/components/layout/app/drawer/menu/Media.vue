<template>
  <v-list-group value="Media">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="
          $formatMessage({
            description: 'Drawer menu for Media',
            defaultMessage: 'Media',
            id: 'Hl9H/B',
          })
        "
        prepend-icon="i-mdi:book-cog"
      />
    </template>

    <v-list-item
      to="/media/analysis"
      :title="
        $formatMessage({
          description: 'Drawer menu for Media > Media Analysis',
          defaultMessage: 'Media Analysis',
          id: 'DxtDpt',
        })
      "
    />

  </v-list-group>
</template>
