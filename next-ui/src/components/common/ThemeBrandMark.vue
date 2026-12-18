<template>
  <span
    class="k-brand-mark"
    :class="`k-brand-mark--${size}`"
    role="img"
    :aria-label="label"
  >
    <span class="k-brand-mark__glyph" aria-hidden="true">{{ glyph }}</span>
  </span>
</template>

<script setup lang="ts">
import { useAppStore } from '@/stores/app'

withDefaults(
  defineProps<{
    size?: 'sm' | 'md' | 'lg' | 'xl'
    label?: string
  }>(),
  { size: 'md', label: 'Komga' },
)

const appStore = useAppStore()
const glyph = computed(() => (appStore.visualStyle === 'cel' ? 'K' : '墨'))
</script>

<style scoped>
.k-brand-mark {
  --brand-size: 32px;
  width: var(--brand-size);
  height: var(--brand-size);
  display: inline-grid;
  place-items: center;
  flex: none;
  user-select: none;
  box-sizing: border-box;
  line-height: 1;
  position: relative;
  overflow: hidden;
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease, box-shadow 160ms ease;
}
.k-brand-mark--sm { --brand-size: 24px; }
.k-brand-mark--md { --brand-size: 32px; }
.k-brand-mark--lg { --brand-size: 72px; }
.k-brand-mark--xl { --brand-size: 112px; }
.k-brand-mark__glyph {
  font-size: calc(var(--brand-size) * 0.54);
  font-weight: 900;
  line-height: 1;
  transform: translateY(-0.03em);
}
/* Cel Panel: ink square + hard shadow */
html[data-k-style='cel'] .k-brand-mark {
  background: var(--k-primary);
  color: var(--k-primary-contrast);
  border: max(1.5px, calc(var(--brand-size) * 0.055)) solid var(--k-outline);
  border-radius: calc(var(--brand-size) * 0.27);
  box-shadow: calc(var(--brand-size) * 0.1) calc(var(--brand-size) * 0.1) 0 var(--k-outline);
  font-family: var(--k-font-display);
  transform: skew(-4deg);
}
/* Shanshui: vermilion seal */
html[data-k-style='shanshui'] .k-brand-mark {
  background: var(--k-surface);
  color: var(--k-primary);
  border: max(1.5px, calc(var(--brand-size) * 0.032)) solid var(--k-primary);
  border-radius: calc(var(--brand-size) * 0.1);
  font-family: var(--k-font-display);
  transform: rotate(-3deg);
}
/* Mono Ink: pure black / white stamp */
html[data-k-style='mono'] .k-brand-mark {
  background: var(--k-primary);
  color: var(--k-primary-contrast);
  border: max(1px, calc(var(--brand-size) * 0.045)) solid var(--k-outline);
  border-radius: calc(var(--brand-size) * 0.12);
  font-family: var(--k-font-display);
}
html[data-k-style='cel'] .k-brand-mark::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: radial-gradient(circle, rgba(255, 255, 255, 0.28) 1px, transparent 1.2px);
  background-size: 7px 7px;
  opacity: 0.45;
  pointer-events: none;
}
</style>
