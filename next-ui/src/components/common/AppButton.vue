<template>
  <v-btn
    v-bind="$attrs"
    :variant="resolvedVariant"
    :color="resolvedColor"
    :size="size"
  >
    <slot />
  </v-btn>
</template>

<script setup lang="ts">
defineOptions({ inheritAttrs: false })

const props = withDefaults(
  defineProps<{
    variant?: 'primary' | 'secondary' | 'text' | 'danger' | 'warning'
    size?: 'x-small' | 'small' | 'default' | 'large'
  }>(),
  { variant: 'secondary', size: 'small' },
)

const resolvedVariant = computed(() => {
  if (props.variant === 'primary') return 'flat'
  if (props.variant === 'text') return 'text'
  return 'tonal'
})

const resolvedColor = computed(() => {
  if (props.variant === 'primary') return 'primary'
  if (props.variant === 'danger') return 'error'
  if (props.variant === 'warning') return 'warning'
  return undefined
})
</script>
