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
    <v-list-item
      to="/media/missing-posters"
      :title="$formatMessage({ description: 'Drawer: missing posters', defaultMessage: '缺失封面', id: 'fork.media.missing_posters' })"
    />
    <v-list-item
      to="/media/duplicate-files"
      :title="$formatMessage({ description: 'Drawer: duplicate files', defaultMessage: '重复文件', id: 'fork.media.duplicate_files' })"
    />
    <v-list-item
      to="/media/duplicate-pages/known"
      :title="$formatMessage({ description: 'Drawer: duplicate pages known', defaultMessage: '重复页面（已知）', id: 'fork.media.duplicate_pages_known' })"
    />
    <v-list-item
      to="/media/duplicate-pages/unknown"
      :title="$formatMessage({ description: 'Drawer: duplicate pages unknown', defaultMessage: '重复页面（未知）', id: 'fork.media.duplicate_pages_unknown' })"
    />
  </v-list-group>
</template>
