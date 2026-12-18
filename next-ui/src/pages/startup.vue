<template>
  <v-container max-width="550px">
    <div class="k-startup-brand">
      <ThemeBrandMark size="xl" />
      <div class="k-startup-brand__name">Komga</div>
    </div>
    <v-row>
      <v-col>
        <v-progress-linear
          indeterminate
          color="primary"
        />
      </v-col>
    </v-row>
  </v-container>
</template>

<script lang="ts" setup>
import ThemeBrandMark from '@/components/common/ThemeBrandMark.vue'
import { useCurrentUser } from '@/colada/users'

definePage({ alias: '/next' })

async function checkAuthenticated() {
  const router = useRouter()
  const route = useRoute()
  const { data, error, refresh } = useCurrentUser()

  await refresh()
  if (data.value) {
    await nextTick()
    if (route.query.redirect) {
      void router.push(route.query.redirect.toString())
    } else {
      void router.push('/')
    }
  } else if (error.value) {
    await nextTick()
    void router.push({ name: '/login', query: { redirect: route.query.redirect } })
  }
}

onMounted(() => checkAuthenticated())

// TODO: exchange header token for cookie
</script>

<route lang="yaml">
meta:
  layout: single
  noAuth: true
</route>


<style scoped>
.k-startup-brand {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  padding: 64px 0 36px;
}
.k-startup-brand__name {
  font-family: var(--k-font-display);
  font-size: 30px;
  font-weight: 800;
  color: var(--k-ink);
}
</style>
