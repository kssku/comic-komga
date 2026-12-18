<template>
  <v-btn
    :loading="isLoading"
    prepend-icon="i-mdi:tag-outline"
    variant="text"
    color="grey"
    size="small"
    class="text-body-small"
  >
    {{ buildVersion || $formatMessage(commonMessages.error) }}
  </v-btn>
</template>

<script setup lang="ts">
import { commonMessages } from '@/utils/i18n/common-messages'
import { useActuatorInfo } from '@/colada/actuator-info'

const { buildVersion, isLoading } = useActuatorInfo()
</script>
