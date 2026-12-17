<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      title="账号详情"
      :subtitle="$formatMessage(fork.account.detailsSubtitle)"
      icon="i-mdi:account-circle-outline"
    />
    <EmptyStateNetworkError v-if="error" />

    <template v-else-if="currentUser">
      <UserDetails :user="currentUser">
        <template #actions>
          <AppButton
            variant="secondary"
            @click="changePassword()"
            @mouseenter="dialogConfirmEdit.activator = $event.currentTarget"
          >
            {{
              $formatMessage({
                description: 'User details screen: change password button',
                defaultMessage: 'Change password',
                id: 'sGsWvI',
              })
            }}
          </AppButton>
        </template>
      </UserDetails>
    </template>
  </v-container>
</template>

<script lang="ts" setup>
import { useCurrentUser, useUpdateUserPassword } from '@/colada/users'
import { commonMessages } from '@/utils/i18n/common-messages'
import { storeToRefs } from 'pinia'
import { type DialogResult, useDialogsStore } from '@/stores/dialogs'
import UserFormChangePassword from '@/components/user/form/ChangePassword.vue'
import { useMessagesStore } from '@/stores/messages'
import { useIntl } from 'vue-intl'
import { useDisplay } from 'vuetify'
import EmptyStateNetworkError from '@/components/EmptyStateNetworkError.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import AppButton from '@/components/common/AppButton.vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const intl = useIntl()
const display = useDisplay()

const { data: currentUser, error } = useCurrentUser()
const { mutateAsync: mutateUserPassword } = useUpdateUserPassword()

const { confirmEdit: dialogConfirmEdit } = storeToRefs(useDialogsStore())
const messagesStore = useMessagesStore()

function changePassword() {
  dialogConfirmEdit.value.dialogProps = {
    title: intl.formatMessage(commonMessages.changePasswordDialogTitle),
    subtitle: currentUser.value?.email,
    maxWidth: 400,
    closeOnSave: false,
    fullscreen: display.xs.value,
  }
  dialogConfirmEdit.value.slots = {
    default: {
      component: markRaw(UserFormChangePassword),
      props: {},
    },
  }
  // password change initiated with an empty string
  dialogConfirmEdit.value.record = ''
  dialogConfirmEdit.value.callback = handleDialogConfirmation
}

function handleDialogConfirmation(
  result: DialogResult,
  hideDialog: () => void,
  setLoading: (isLoading: boolean) => void,
) {
  if (result === 'cancel') return

  setLoading(true)

  mutateUserPassword({
    userId: currentUser.value!.id,
    newPassword: dialogConfirmEdit.value.record as string,
  })
    ?.then(() => {
      hideDialog()
      messagesStore.messages.push({
        description:
          "Snackbar notification shown upon successful current user's password modification",
        defaultMessage: 'Password changed',
        id: '0FEy0X',
      })
    })
    .catch((error) => {
      messagesStore.messages.push(error?.cause?.message ?? commonMessages.networkError)
      setLoading(false)
    })
}
</script>
