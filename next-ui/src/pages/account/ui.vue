<template>
  <PageFrame width="narrow">
    <PageHeader
      eyebrow="SYSTEM / APPEARANCE"
      title="外观"
      subtitle="选择明暗模式与视觉风格，立即生效并自动保存。"
      icon="i-mdi:palette-outline"
    />

    <section class="k-surface appearance-card">
      <div class="k-eyebrow">MODE / 明暗</div>
      <h2 class="appearance-heading">明暗模式</h2>
      <p class="appearance-desc">跟随系统时会读取操作系统外观，并随系统变化自动切换。</p>
      <div class="mode-grid">
        <button
          v-for="mode in ThemeModeMetaList"
          :key="mode.id"
          type="button"
          class="appearance-choice"
          :class="{ on: appStore.theme === mode.id }"
          :aria-pressed="appStore.theme === mode.id"
          @click="appStore.theme = mode.id"
        >
          <v-icon :icon="mode.icon" size="18" />
          <span>{{ mode.name }}</span>
        </button>
      </div>
    </section>

    <section class="k-surface appearance-card">
      <div class="k-eyebrow">STYLE / 视觉风格</div>
      <h2 class="appearance-heading">视觉风格</h2>
      <p class="appearance-desc">三套风格共用同一套布局与字号；切换风格只替换视觉语言。</p>
      <div class="style-grid">
        <button
          v-for="style in VisualStyleMetaList"
          :key="style.id"
          type="button"
          class="style-choice"
          :class="[style.id, { on: appStore.visualStyle === style.id }]"
          :aria-pressed="appStore.visualStyle === style.id"
          @click="appStore.visualStyle = style.id"
        >
          <span class="style-art">
            <span class="style-sun" />
            <span class="style-hill" />
            <span v-if="style.id === 'cel'" class="style-dots" />
          </span>
          <span class="style-meta">
            <span class="style-name">{{ style.name }}</span>
            <span class="style-tag">{{ style.tagline }}</span>
          </span>
          <span v-if="appStore.visualStyle === style.id" class="style-check">已选</span>
        </button>
      </div>
    </section>

    <p class="appearance-note">
      当前：{{ currentModeLabel }} · {{ currentStyleLabel }}。快捷键和外观面板与本页共享同一份偏好。
    </p>
  </PageFrame>
</template>

<script lang="ts" setup>
import { useAppStore } from '@/stores/app'
import { ThemeModeMetaList, VisualStyleMetaList } from '@/types/appearance'
import PageFrame from '@/components/common/PageFrame.vue'
import PageHeader from '@/components/common/PageHeader.vue'

const appStore = useAppStore()
const currentModeLabel = computed(() => ThemeModeMetaList.find((m) => m.id === appStore.theme)?.name ?? '系统')
const currentStyleLabel = computed(
  () => VisualStyleMetaList.find((s) => s.id === appStore.visualStyle)?.name ?? '赛璐璐分镜',
)
</script>

<style scoped>
.appearance-card { padding: 20px 22px; }
.appearance-heading {
  margin: 0 0 4px;
  font-family: var(--k-font-display);
  font-size: 22px;
  font-weight: 800;
  letter-spacing: var(--k-title-tracking);
  color: var(--k-ink);
}
.appearance-desc {
  margin: 0 0 14px;
  color: var(--k-ink-soft);
  font-size: 12.5px;
  line-height: 1.65;
}
.mode-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}
.appearance-choice {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-height: 42px;
  padding: 8px;
  border: var(--k-outline-width) solid var(--k-outline);
  border-radius: var(--k-control-radius);
  background: var(--k-surface);
  color: var(--k-ink-soft);
  font: 700 12.5px var(--k-font-body);
  cursor: pointer;
}
.appearance-choice:hover { background: var(--k-surface-2); color: var(--k-ink); }
.appearance-choice.on {
  background: var(--k-primary);
  color: var(--k-primary-contrast);
  box-shadow: var(--k-btn-shadow);
}
.style-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
.style-choice {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 8px;
  text-align: left;
  border: var(--k-outline-width) solid var(--k-outline);
  border-radius: var(--k-control-radius);
  background: var(--k-surface);
  color: var(--k-ink);
  cursor: pointer;
  transition: transform 160ms ease, box-shadow 160ms ease;
}
.style-choice:hover { transform: translateY(-2px); }
.style-choice.on { box-shadow: var(--k-shadow); border-color: var(--k-primary); }
.style-art {
  position: relative;
  display: block;
  aspect-ratio: 1.45 / 1;
  overflow: hidden;
  border-radius: calc(var(--k-control-radius) - 2px);
  border: 1px solid rgba(0,0,0,.16);
}
.style-choice.cel .style-art { background: linear-gradient(135deg, #3B5BFF, #FF5C8A); }
.style-choice.shanshui .style-art { background: #F3EFE3; }
.style-choice.mono .style-art { background: #FFFFFF; border-color: #0A0A0A; }
.style-sun, .style-hill, .style-dots { position: absolute; display: block; }
.style-choice.cel .style-sun { right: 10px; top: 10px; width: 26px; height: 26px; border-radius: 50%; background: #FFB84D; border: 1.5px solid #1B1B2F; }
.style-choice.cel .style-hill { left: -12%; right: -12%; bottom: -14%; height: 42%; background: rgba(27,27,47,.8); border-radius: 50% 50% 0 0; }
.style-choice.cel .style-dots { inset: 0; background-image: radial-gradient(circle, rgba(255,255,255,.35) 1.1px, transparent 1.3px); background-size: 8px 8px; }
.style-choice.shanshui .style-art { background-image: radial-gradient(circle, rgba(26,25,22,.13) 1px, transparent 1.2px); background-size: 8px 8px; }
.style-choice.shanshui .style-sun { right: 10px; top: 10px; width: 14px; height: 14px; border-radius: 50%; background: #B33A2B; }
.style-choice.shanshui .style-hill { left: -10%; right: -10%; bottom: 0; height: 38%; background: #1A1916; border-radius: 50% 50% 0 0; }
.style-choice.mono .style-sun { right: 10px; top: 10px; width: 14px; height: 14px; border-radius: 50%; background: #0A0A0A; }
.style-choice.mono .style-hill { left: -10%; right: -10%; bottom: 0; height: 34%; background: #0A0A0A; border-radius: 50% 50% 0 0; }
.style-meta { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.style-name { font-size: 13px; font-weight: 800; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.style-tag { font-size: 10px; color: var(--k-ink-faint); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.style-check {
  position: absolute; right: 12px; top: 12px;
  padding: 2px 6px; border-radius: 999px;
  background: var(--k-primary); color: var(--k-primary-contrast);
  border: 1.5px solid var(--k-outline);
  font-family: var(--k-font-mono); font-size: 8px; font-weight: 700;
}
.appearance-note { margin: 0; color: var(--k-ink-faint); font-size: 11.5px; line-height: 1.6; }
/* paired dark-mode thumbnails */
html[data-k-mode='dark'] .style-choice.cel .style-art {
  background: linear-gradient(135deg, #0D1020 0%, #29346C 55%, #FF6B9A 100%);
}
html[data-k-mode='dark'] .style-choice.cel .style-sun {
  background: #FFC857;
  border-color: #F4F1FF;
}
html[data-k-mode='dark'] .style-choice.cel .style-hill {
  background: rgba(7, 10, 20, 0.82);
}
html[data-k-mode='dark'] .style-choice.shanshui .style-art {
  background-color: #1B1916;
  background-image: radial-gradient(circle, rgba(239, 231, 214, 0.14) 1px, transparent 1.2px);
}
html[data-k-mode='dark'] .style-choice.shanshui .style-sun { background: #D25A4A; }
html[data-k-mode='dark'] .style-choice.shanshui .style-hill { background: #EFE7D6; opacity: 0.72; }
html[data-k-mode='dark'] .style-choice.mono .style-art {
  background: #0A0A0A;
  border-color: #555555;
}
html[data-k-mode='dark'] .style-choice.mono .style-sun,
html[data-k-mode='dark'] .style-choice.mono .style-hill { background: #F5F5F5; }

@media (max-width: 600px) {
  .appearance-card { padding: 16px; }
  .style-grid { grid-template-columns: 1fr; }
  .style-choice { flex-direction: row; align-items: center; }
  .style-art { width: 120px; flex: none; }
}
</style>
