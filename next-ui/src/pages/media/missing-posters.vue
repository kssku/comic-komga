<template>
  <div />
</template>

<script lang="ts" setup>
import { useRouter } from 'vue-router'

const router = useRouter()

// 自制版封面已迁移到内容寻址镜像树，旧 poster DB 筛选不再代表“缺失封面”。
// 保留旧地址，但不再跳到会误显示全库书籍的错误筛选结果。
void router.replace('/media/analysis')
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
