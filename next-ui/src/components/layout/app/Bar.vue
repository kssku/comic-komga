<template>
  <v-app-bar elevation="1">
    <template #prepend>
      <v-hover v-slot="{ isHovering, props }">
        <v-app-bar-nav-icon
          v-bind="props"
          @click="appStore.drawer = !appStore.drawer"
        >
          <template #default>
            <KTooltip
              activator="parent"
              location="end"
              :text="tooltipMessage"
            />

            <v-icon
              :icon="
                display.mobile.value
                  ? 'i-mdi:menu'
                  : isHovering
                    ? appStore.drawer
                      ? 'i-tabler:layout-sidebar-left-collapse'
                      : 'i-tabler:layout-sidebar-left-expand'
                    : 'i-tabler:layout-sidebar'
              "
            />
          </template>
        </v-app-bar-nav-icon>
      </v-hover>
    </template>

    <v-app-bar-title v-if="display.smAndUp.value">
      <RouterLink to="/" class="k-topbar-brand" aria-label="Komga">
        <ThemeBrandMark size="md" />
        <span>Komga</span>
      </RouterLink>
    </v-app-bar-title>

    <template #append>
      <div class="d-flex align-center ga-2 pe-2">
        <LibrarySwitcher />
        <PipelineCapsule />
        <AppearanceButton />
        <UserMenu />
      </div>
    </template>
  </v-app-bar>
</template>

<script setup lang="ts">
import { useAppStore } from '@/stores/app'
import LibrarySwitcher from '@/components/layout/app/LibrarySwitcher.vue'
import PipelineCapsule from '@/components/layout/app/PipelineCapsule.vue'
import AppearanceButton from '@/components/layout/app/AppearanceButton.vue'
import ThemeBrandMark from '@/components/common/ThemeBrandMark.vue'
import { useIntl } from 'vue-intl'
import { useDisplay } from 'vuetify'

const intl = useIntl()
const display = useDisplay()

const appStore = useAppStore()

const expandMessage = intl.formatMessage({
  description: 'Sidebar button: tooltip expand',
  defaultMessage: 'Expand sidebar',
  id: 'RTNaxB',
})
const collapseMessage = intl.formatMessage({
  description: 'Sidebar button: tooltip collapse',
  defaultMessage: 'Collapse sidebar',
  id: '0JF9f5',
})
const tooltipMessage = computed(() =>
  display.mobile.value ? expandMessage : appStore.drawer ? collapseMessage : expandMessage,
)
</script>


<style scoped>
.k-topbar-brand {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: inherit;
  text-decoration: none;
  font-family: var(--k-font-display);
  font-weight: 800;
  letter-spacing: var(--k-title-tracking);
}
</style>
