<template>
  <svg :viewBox="`0 0 ${width} ${height}`" preserveAspectRatio="none" class="sparkline">
    <polyline v-if="points" :points="points" fill="none" :stroke="strokeColor" stroke-width="1.5" vector-effect="non-scaling-stroke" />
  </svg>
</template>

<script setup lang="ts">
const props = withDefaults(
  defineProps<{
    values: number[]
    color?: string
    height?: number
    width?: number
  }>(),
  { color: 'primary', height: 28, width: 120 },
)

const strokeColor = computed(() => `rgb(var(--v-theme-${props.color}))`)

const points = computed(() => {
  const v = props.values
  if (v.length < 2) return ''
  const min = Math.min(...v)
  const max = Math.max(...v)
  const span = max - min || 1
  return v
    .map((val, i) => {
      const x = (i / (v.length - 1)) * props.width
      const y = props.height - 2 - ((val - min) / span) * (props.height - 4)
      return `${x.toFixed(1)},${y.toFixed(1)}`
    })
    .join(' ')
})
</script>

<style scoped>
.sparkline {
  width: 100%;
  height: 100%;
  display: block;
}
</style>
