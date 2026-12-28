<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { FacilityRoute, RouteStep } from '../types'

const props = defineProps<{ routes: FacilityRoute[] }>()
const emit = defineEmits<{ (event: 'preview', url: string): void }>()
const activeRouteId = ref<number | null>(null)
const stepIndex = ref(0)

const activeRoute = computed<FacilityRoute | null>(() => {
  if (!props.routes.length) return null
  const found = props.routes.find((route) => route.id === activeRouteId.value)
  return found ?? props.routes[0]
})
const steps = computed<RouteStep[]>(() => activeRoute.value?.steps ?? [])
const current = computed<RouteStep | null>(() => steps.value[stepIndex.value] ?? null)
const total = computed(() => steps.value.length)
const isLast = computed(() => total.value > 0 && stepIndex.value === total.value - 1)
const progress = computed(() => (total.value ? Math.round(((stepIndex.value + 1) / total.value) * 100) : 0))

watch(activeRoute, () => { stepIndex.value = 0 })
watch(() => props.routes, () => { activeRouteId.value = props.routes[0]?.id ?? null; stepIndex.value = 0 }, { immediate: true })

function next() {
  if (stepIndex.value < total.value - 1) stepIndex.value += 1
}
function prev() {
  if (stepIndex.value > 0) stepIndex.value -= 1
}
function goto(index: number) {
  if (index >= 0 && index < total.value) stepIndex.value = index
}
const directionLabel: Record<string, string> = {
  STRAIGHT: '直行', LEFT: '左转', RIGHT: '右转', UP: '上楼', DOWN: '下楼', ARRIVE: '到达', OTHER: '注意',
}
</script>

<template>
  <div v-if="!routes.length" class="route-empty">
    该设施还没有已发布的站内路线。现场采集后即可在此查看照片和文字指引。
  </div>
  <div v-else class="route-guide">
    <div v-if="routes.length > 1" class="route-switch" role="tablist" aria-label="选择路线">
      <button v-for="route in routes" :key="route.id" role="tab"
        :class="{ active: activeRoute?.id === route.id }" @click="activeRouteId = route.id">
        {{ route.routeName }}
      </button>
    </div>

    <div class="route-start">
      <span class="route-start-label">起点</span>
      <strong>{{ activeRoute?.startPointDesc }}</strong>
      <span v-if="activeRoute?.endPointDesc" class="route-end">终点：{{ activeRoute.endPointDesc }}</span>
    </div>

    <div class="route-progress">
      <div class="route-progress-bar" :style="{ width: progress + '%' }" />
      <span class="route-progress-text">第 {{ stepIndex + 1 }} 步 / 共 {{ total }} 步</span>
    </div>

    <article v-if="current" class="step-card" :class="{ 'step-last': isLast }">
      <div class="step-head">
        <span class="step-no">{{ current.stepOrder }}</span>
        <span v-if="current.direction" class="step-dir">{{ directionLabel[current.direction] ?? current.direction }}</span>
        <span v-if="current.floorDesc" class="step-floor">{{ current.floorDesc }}</span>
      </div>
      <p class="step-instruction">{{ current.instruction }}</p>
      <p v-if="current.landmark" class="step-meta">关键地标：{{ current.landmark }}</p>
      <p v-if="current.distanceDesc" class="step-meta">距离提示：{{ current.distanceDesc }}</p>
      <p v-if="current.stepNote" class="step-meta">补充：{{ current.stepNote }}</p>

      <div v-if="current.photoStatus === 'APPROVED' && current.photoUrl" class="step-photo">
        <img :src="current.photoUrl" :alt="'第' + current.stepOrder + '步现场照片'" loading="lazy"
          @click="emit('preview', current.photoUrl as string)" />
        <span class="step-photo-tip">点击放大</span>
      </div>
      <div v-else-if="current.photoStatus === 'PRIVACY_PENDING'" class="step-photo-missing">
        本步骤照片尚未通过隐私审核，暂不显示。请按文字指引行走。
      </div>
      <div v-else class="step-photo-missing">本步骤暂无现场照片，请按文字指引行走。</div>
    </article>

    <div class="step-actions">
      <button class="ghost-button" :disabled="stepIndex === 0" @click="prev">上一步</button>
      <div class="step-dots">
        <button v-for="(_, index) in steps" :key="index" class="dot" :class="{ on: index === stepIndex }"
          :aria-label="'跳到第' + (index + 1) + '步'" @click="goto(index)" />
      </div>
      <button v-if="!isLast" class="primary-button" @click="next">下一步</button>
      <span v-else class="arrive-tip">已到达，请确认厕所位置</span>
    </div>

    <ol class="step-overview">
      <li v-for="(step, index) in steps" :key="step.stepOrder" :class="{ on: index === stepIndex }"
        @click="goto(index)">
        {{ index + 1 }}. {{ step.instruction }}
      </li>
    </ol>
  </div>
</template>
