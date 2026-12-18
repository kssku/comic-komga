<template>
  <v-btn
    v-bind="$attrs"
    :variant="resolvedVariant"
    :color="resolvedColor"
    :size="size"
    class="k-btn"
    :class="`k-btn--${variant}`"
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

<style scoped>
.k-btn {
  font-family: var(--k-font-body);
  font-weight: 700;
  letter-spacing: 0;
  text-transform: none;
  border-radius: var(--k-control-radius) !important;
  border: var(--k-btn-border-width) solid var(--k-outline);
  box-shadow: var(--k-btn-shadow);
  transition: transform 140ms ease, box-shadow 140ms ease, background-color 140ms ease;
}
.k-btn--primary {
  background: var(--k-primary) !important;
  color: var(--k-primary-contrast) !important;
}
.k-btn--secondary {
  background: var(--k-surface) !important;
  color: var(--k-ink) !important;
}
.k-btn--danger {
  background: transparent !important;
  color: var(--k-error) !important;
  border-color: var(--k-error);
  box-shadow: none;
}
.k-btn--warning {
  background: transparent !important;
  color: var(--k-warning) !important;
  border-color: var(--k-warning);
  box-shadow: none;
}
.k-btn--text {
  background: transparent !important;
  color: var(--k-primary) !important;
  border-color: transparent;
  box-shadow: none;
}
.k-btn--primary:hover,
.k-btn--secondary:hover {
  transform: translate(-1px, -1px);
  box-shadow: var(--k-shadow);
}
.k-btn--primary:active,
.k-btn--secondary:active {
  transform: translate(1px, 1px);
  box-shadow: none;
}
</style>
