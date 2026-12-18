<template>
  <v-menu
    :close-on-content-click="false"
    location="bottom end"
    offset="10"
    transition="fade-transition"
  >
    <template #activator="{ props }">
      <v-icon-btn
        v-bind="props"
        icon="i-mdi:palette-outline"
        variant="text"
        size="small"
        aria-label="外观设置"
        title="外观"
        class="k-appearance-trigger"
      />
    </template>

    <div class="k-appearance-panel">
      <div class="k-appearance-head">
        <div>
          <div class="k-eyebrow">APPEARANCE / 外观</div>
          <div class="k-appearance-title">外观</div>
        </div>
        <div class="k-appearance-seal">观</div>
      </div>

      <div class="k-appearance-label">
        <span>明暗模式</span>
        <span>MODE</span>
      </div>
      <div class="k-mode-row">
        <button
          v-for="mode in ThemeModeMetaList"
          :key="mode.id"
          type="button"
          class="k-mode-btn"
          :class="{ on: appStore.theme === mode.id }"
          :aria-pressed="appStore.theme === mode.id"
          @click="appStore.theme = mode.id"
        >
          <v-icon :icon="mode.icon" size="14" />
          {{ mode.name }}
        </button>
      </div>

      <div class="k-appearance-label">
        <span>视觉风格</span>
        <span>STYLE</span>
      </div>
      <div class="k-style-grid">
        <button
          v-for="style in VisualStyleMetaList"
          :key="style.id"
          type="button"
          class="k-style-card"
          :class="[style.id, { on: appStore.visualStyle === style.id }]"
          :aria-pressed="appStore.visualStyle === style.id"
          @click="appStore.visualStyle = style.id"
        >
          <span class="k-style-art">
            <span class="k-style-sun"></span>
            <span class="k-style-hill"></span>
          </span>
          <span class="k-style-name">{{ style.name }}</span>
          <span class="k-style-tag">{{ style.tagline }}</span>
          <span v-if="appStore.visualStyle === style.id" class="k-style-check">✓</span>
        </button>
      </div>

      <div class="k-appearance-foot">
        <RouterLink to="/account/ui">更多外观设置 →</RouterLink>
        <span>自动保存</span>
      </div>
    </div>
  </v-menu>
</template>

<script setup lang="ts">
import { useAppStore } from '@/stores/app'
import { ThemeModeMetaList, VisualStyleMetaList } from '@/types/appearance'

const appStore = useAppStore()
</script>

<style scoped>
.k-appearance-panel {
  width: 390px;
  max-width: calc(100vw - 24px);
  padding: 16px 16px 14px;
  background: var(--k-surface);
  color: var(--k-ink);
  border: var(--k-outline-width) solid var(--k-outline);
  border-radius: var(--k-card-radius);
  box-shadow: var(--k-shadow);
}
.k-appearance-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 0 2px 10px;
}
.k-appearance-title {
  font-family: var(--k-font-display);
  font-size: 24px;
  line-height: 1.1;
  font-weight: 800;
  letter-spacing: var(--k-title-tracking);
}
html[data-k-style='cel'] .k-appearance-title {
  transform: var(--k-display-skew);
  transform-origin: left center;
}
.k-appearance-seal {
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border: 1.5px solid var(--k-primary);
  color: var(--k-primary);
  border-radius: 4px;
  font-family: var(--k-font-display);
  font-size: 16px;
  font-weight: 700;
  transform: rotate(4deg);
}
.k-appearance-label {
  display: flex;
  justify-content: space-between;
  margin: 4px 2px 7px;
  font-family: var(--k-font-mono);
  font-size: 9px;
  letter-spacing: 0.12em;
  color: var(--k-ink-faint);
}
.k-mode-row {
  display: flex;
  gap: 6px;
  margin-bottom: 14px;
}
.k-mode-btn {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 34px;
  padding: 6px 4px;
  border: 1px solid transparent;
  border-radius: var(--k-control-radius);
  background: transparent;
  color: var(--k-ink-soft);
  font: 600 12px var(--k-font-body);
  cursor: pointer;
}
.k-mode-btn:hover { background: var(--k-surface-2); color: var(--k-ink); }
.k-mode-btn.on {
  color: var(--k-primary-contrast);
  background: var(--k-primary);
  border-color: var(--k-outline);
  box-shadow: var(--k-btn-shadow);
}
.k-style-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 9px;
}
.k-style-card {
  position: relative;
  min-width: 0;
  padding: 6px;
  text-align: left;
  border: 1.5px solid var(--k-line);
  border-radius: var(--k-control-radius);
  background: var(--k-surface);
  color: var(--k-ink);
  font-family: var(--k-font-body);
  cursor: pointer;
  transition: transform 160ms ease, box-shadow 160ms ease, border-color 160ms ease;
}
.k-style-card:hover { transform: translateY(-2px); border-color: var(--k-ink-soft); }
.k-style-card.on {
  border-color: var(--k-primary);
  box-shadow: var(--k-btn-shadow);
  transform: translateY(-1px);
}
.k-style-art {
  position: relative;
  display: block;
  aspect-ratio: 1.22 / 1;
  border-radius: calc(var(--k-control-radius) - 2px);
  overflow: hidden;
  border: 1px solid rgba(40, 40, 40, 0.18);
}
.k-style-card.cel .k-style-art { background: linear-gradient(135deg, #3B5BFF, #FF5C8A); }
.k-style-card.shanshui .k-style-art { background: #F3EFE3; }
.k-style-card.mono .k-style-art { background: #FFFFFF; }
.k-style-sun, .k-style-hill { position: absolute; display: block; }
.k-style-card.cel .k-style-sun {
  right: 8px; top: 8px; width: 22px; height: 22px; border-radius: 50%;
  background: #FFB84D; border: 1.5px solid #1B1B2F;
}
.k-style-card.shanshui .k-style-art {
  background-image: radial-gradient(circle, rgba(26,25,22,.16) 1px, transparent 1.2px);
  background-size: 7px 7px;
}
.k-style-card.shanshui .k-style-sun { right: 9px; top: 9px; width: 12px; height: 12px; border-radius: 50%; background: #B33A2B; }
.k-style-card.shanshui .k-style-hill { left: -10%; right: -10%; bottom: 0; height: 34%; background: #1A1916; border-radius: 50% 50% 0 0; }
.k-style-card.mono .k-style-art { border-color: #0A0A0A; }
.k-style-card.mono .k-style-sun { right: 9px; top: 9px; width: 12px; height: 12px; border-radius: 50%; background: #0A0A0A; }
.k-style-card.mono .k-style-hill { left: -10%; right: -10%; bottom: 0; height: 30%; background: #0A0A0A; border-radius: 50% 50% 0 0; }
.k-style-card.cel .k-style-hill { left: -12%; right: -12%; bottom: -16%; height: 44%; background: rgba(27,27,47,.78); border-radius: 50% 50% 0 0; }
.k-style-name {
  display: block; margin: 6px 1px 1px;
  font-size: 11px; font-weight: 800; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.k-style-tag {
  display: block; margin: 0 1px; color: var(--k-ink-faint); font-size: 9px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.k-style-check {
  position: absolute; top: 9px; right: 9px; width: 18px; height: 18px;
  display: grid; place-items: center; border-radius: 50%;
  background: var(--k-primary); color: var(--k-primary-contrast); border: 1.5px solid var(--k-outline);
  font-size: 10px; font-weight: 900;
}
.k-appearance-foot {
  display: flex; justify-content: space-between; align-items: center; gap: 10px;
  margin-top: 12px; padding-top: 10px; border-top: 1px dashed var(--k-line);
  font-size: 11px; color: var(--k-ink-soft);
}
.k-appearance-foot a { color: var(--k-primary); font-weight: 700; text-decoration: none; }
.k-appearance-foot a:hover { text-decoration: underline; }
/* paired dark-mode thumbnails */
html[data-k-mode='dark'] .k-style-card.cel .k-style-art {
  background: linear-gradient(135deg, #0D1020 0%, #29346C 55%, #FF6B9A 100%);
}
html[data-k-mode='dark'] .k-style-card.cel .k-style-sun {
  background: #FFC857;
  border-color: #F4F1FF;
}
html[data-k-mode='dark'] .k-style-card.cel .k-style-hill {
  background: rgba(7, 10, 20, 0.82);
}
html[data-k-mode='dark'] .k-style-card.shanshui .k-style-art {
  background-color: #1B1916;
  background-image: radial-gradient(circle, rgba(239, 231, 214, 0.14) 1px, transparent 1.2px);
}
html[data-k-mode='dark'] .k-style-card.shanshui .k-style-sun { background: #D25A4A; }
html[data-k-mode='dark'] .k-style-card.shanshui .k-style-hill { background: #EFE7D6; opacity: 0.72; }
html[data-k-mode='dark'] .k-style-card.mono .k-style-art {
  background: #0A0A0A;
  border-color: #555555;
}
html[data-k-mode='dark'] .k-style-card.mono .k-style-sun,
html[data-k-mode='dark'] .k-style-card.mono .k-style-hill { background: #F5F5F5; }

@media (max-width: 480px) {
  .k-appearance-panel { width: calc(100vw - 24px); }
  .k-style-tag { font-size: 8px; }
}
</style>
