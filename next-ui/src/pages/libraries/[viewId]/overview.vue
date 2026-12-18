<template>
  <Teleport
    to="#navbar-append-teleport-target"
    defer
  >
    <PosterSizeSlider />
  </Teleport>

  <RouterView />

  <PageFrame v-if="isExactParentRoute" width="wide">
    <div class="overview-page">
      <section class="overview-hero">
        <PageHeader
          eyebrow="CONTENT / 01 · LIBRARY OVERVIEW"
          :title="overviewTitle"
          :subtitle="$formatMessage(fork.overview.subtitle)"
          icon="i-mdi:view-dashboard-outline"
        >
          <v-chip
            v-if="libraries?.length"
            variant="tonal"
            color="primary"
            size="small"
          >
            {{ libraryCountLabel }}
          </v-chip>
          <AppButton
            variant="secondary"
            prepend-icon="i-mdi:tune-variant"
            @click="editSections()"
          >
            {{ $formatMessage(fork.overview.editSections) }}
          </AppButton>
        </PageHeader>

        <div v-if="libraries && libraries.length > 1" class="overview-library-strip">
          <span class="overview-library-label">{{ $formatMessage(fork.overview.libraries) }}</span>
          <RouterLink
            v-for="library in libraries"
            :key="library.id"
            :to="`/libraries/${library.id}/overview`"
            class="overview-library-chip"
          >
            <v-icon icon="i-mdi:bookshelf" size="16" />
            <span>{{ library.name }}</span>
          </RouterLink>
        </div>
      </section>

      <div v-if="overviewSections.length > 0" class="overview-shelves d-flex flex-column ga-4">
        <OverviewSection
          v-for="section in overviewSections"
          :key="section.section"
          ref="childRefs"
          :section="section"
          :library-view-id="libraryViewId"
        />
      </div>

      <div v-if="isPending" class="overview-loading">
        <v-progress-circular indeterminate size="20" color="primary" />
        <span>{{ $formatMessage(fork.overview.loading) }}</span>
      </div>

      <v-card
        v-if="overviewSections.length === 0 || allNoData"
        variant="outlined"
        class="overview-empty"
      >
        <EmptyState
          :title="
            allNoData
              ? $formatMessage(fork.overview.emptyNoData)
              : $formatMessage(fork.overview.emptyNoSections)
          "
          :text="
            allNoData
              ? $formatMessage(fork.overview.emptyNoDataText)
              : $formatMessage(fork.overview.emptyNoSectionsText)
          "
          :icon="allNoData ? 'i-mdi:text-box-search-outline' : 'i-mdi:star-cog'"
          color="primary"
        >
          <AppButton
            variant="secondary"
            prepend-icon="i-mdi:tune-variant"
            @click="editSections()"
          >
            {{ $formatMessage(fork.overview.editSections) }}
          </AppButton>
        </EmptyState>
      </v-card>
    </div>
  </PageFrame>
</template>

<script lang="ts" setup>
import { OverviewSectionsDefault } from '@/types/OverviewSection'
import PosterSizeSlider from '@/components/PosterSizeSlider.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import AppButton from '@/components/common/AppButton.vue'
import PageFrame from '@/components/common/PageFrame.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { useGetLibrariesByViewId } from '@/composables/libraries'
import { useClientSettingsUser, useUpdateClientSettingsUser } from '@/colada/client-settings'
import {
  ClientSettingUser,
  type ClientSettingUserOverviewSection,
} from '@/types/ClientSettingsUser'
import { storeToRefs } from 'pinia'
import { type DialogResult, useDialogsStore } from '@/stores/dialogs'
import { commonMessages } from '@/utils/i18n/common-messages'
import { defineMessage, useIntl } from 'vue-intl'
import { useDisplay } from 'vuetify'
import ReorderOverviewSections from '@/components/ReorderOverviewSections.vue'
import { useMessagesStore } from '@/stores/messages'
import type OverviewSection from '@/components/OverviewSection.vue'
import { BrowsingContextKey } from '@/functions/browsing-context'
import { useLibraryViewStore } from '@/stores/library-view'

const intl = useIntl()
const display = useDisplay()
const route = useRoute('/libraries/[viewId]/overview')
const libraryViewId = route.params.viewId

const {
  libraries,
  isPinned,
  isAll,
  isUnpinned,
  isSingle,
  library,
} = useGetLibrariesByViewId(libraryViewId)
const overviewTitle = computed(() => {
  if (isSingle.value && library.value?.name) return library.value.name
  if (isPinned.value) return intl.formatMessage(fork.overview.titlePinned)
  if (isUnpinned.value) return intl.formatMessage(fork.overview.titleUnpinned)
  return intl.formatMessage(fork.overview.titleAll)
})
const libraryCountLabel = computed(() => `${libraries.value?.length ?? 0} 个书库`)

provide(
  BrowsingContextKey,
  computed(() => ({ type: 'libraryView', id: libraryViewId, subType: 'overview' })),
)

const isExactParentRoute = computed(() => route.name === '/libraries/[viewId]/overview')

const libraryViewStore = useLibraryViewStore()
if (isExactParentRoute.value) {
  libraryViewStore.saveState(libraryViewId, 'overview')
}

const { userSettings } = useClientSettingsUser()
const overviewSections = computed(() => {
  return (
    userSettings.value[ClientSettingUser.NextUIOverviewSections]?.[libraryViewId] ??
    OverviewSectionsDefault
  )
})

const childRefs = ref<InstanceType<typeof OverviewSection>[]>([])
const allNoData = computed(
  () => childRefs.value.every((it) => it.hasNoData === true) && overviewSections.value.length > 0,
)
const isPending = computed(() => childRefs.value.some((it) => it.isPending === true))

const { confirmEdit: dialogConfirmEdit } = storeToRefs(useDialogsStore())
const { mutateAsync } = useUpdateClientSettingsUser()
const messagesStore = useMessagesStore()

function editSections() {
  dialogConfirmEdit.value.dialogProps = {
    title: intl.formatMessage(editMessage),
    maxWidth: 500,
    cardTextProps: {
      class: 'px-0',
    },
    closeOnSave: false,
    scrollable: false,
    fullscreen: display.xs.value,
  }
  dialogConfirmEdit.value.slots = {
    default: {
      component: markRaw(ReorderOverviewSections),
    },
  }
  dialogConfirmEdit.value.record = toValue(overviewSections)
  dialogConfirmEdit.value.callback = (
    result: DialogResult,
    hideDialog: () => void,
    setLoading: (isLoading: boolean) => void,
  ) => {
    if (result === 'cancel') return

    setLoading(true)

    const updatedSections = dialogConfirmEdit.value.record as ClientSettingUserOverviewSection[]
    const newSettings = { ...userSettings.value[ClientSettingUser.NextUIOverviewSections] }
    newSettings[libraryViewId] = updatedSections

    mutateAsync({ [ClientSettingUser.NextUIOverviewSections]: newSettings })
      .then(() => {
        hideDialog()
      })
      .catch((error) => {
        messagesStore.messages.push(error?.cause?.message ?? commonMessages.networkError)
        setLoading(false)
      })
  }
}

const editMessage = defineMessage({
  description: 'Edit overview sections: title',
  defaultMessage: 'Edit view',
  id: '3J6FI8',
})
</script>

<style scoped>
.overview-page {
  display: flex;
  flex-direction: column;
  gap: var(--k-section-gap);
}
.overview-hero {
  position: relative;
  overflow: hidden;
  padding: 20px 22px;
  border: var(--k-outline-width) solid var(--k-outline);
  border-radius: var(--k-card-radius);
  background-color: var(--k-surface);
  background-image: var(--k-hero-bg);
  box-shadow: var(--k-shadow);
}
.overview-hero::after {
  content: '';
  position: absolute;
  right: -38px;
  top: -38px;
  width: 150px;
  height: 150px;
  border-radius: 50%;
  background-image: radial-gradient(circle, var(--k-halftone) 1.2px, transparent 1.4px);
  background-size: 9px 9px;
  pointer-events: none;
  opacity: 0.75;
}
.overview-library-strip {
  position: relative;
  z-index: 1;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--k-line);
}
.overview-library-label {
  margin-right: 2px;
  color: var(--k-ink-faint);
  font-family: var(--k-font-mono);
  font-size: 10px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}
.overview-library-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border: var(--k-outline-width) solid var(--k-outline);
  border-radius: var(--k-control-radius);
  background: var(--k-surface-2);
  color: var(--k-ink);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
  transition: background 0.15s ease, color 0.15s ease;
}
.overview-library-chip:hover {
  background: var(--k-primary);
  color: var(--k-primary-contrast);
}
.overview-shelves {
  display: flex;
  flex-direction: column;
  gap: var(--k-content-gap);
}
.overview-loading {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 4px;
  color: var(--k-ink-soft);
  font-size: 13px;
}
.overview-empty {
  border-radius: var(--k-card-radius) !important;
  border-color: var(--k-line) !important;
  background: var(--k-surface) !important;
}
@media (max-width: 600px) {
  .overview-hero {
    padding: 14px;
    border-radius: var(--k-card-radius);
  }
}
</style>

<route lang="yaml">
meta:
  requiresRole: USER
</route>
