import { onMounted, onUnmounted } from 'vue'
import { storeToRefs } from 'pinia'
import { usePipelineStore } from '@/stores/pipeline'

export function usePipelineSummary() {
  const store = usePipelineStore()
  onMounted(() => store.acquire())
  onUnmounted(() => store.release())
  return {
    ...storeToRefs(store),
    load: store.load,
  }
}
