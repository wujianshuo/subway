<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import ToiletMap from './components/ToiletMap.vue'
import AdminReviewPanel from './components/AdminReviewPanel.vue'
import { getStationFacilities, getStationFacilityCandidates, getStations } from './services/api'
import type { Facility, FacilityReferenceCandidate, Station } from './types'

const activeView = ref<'finder' | 'admin'>('finder')
const stations = ref<Station[]>([])
const facilities = ref<Facility[]>([])
const referenceCandidates = ref<FacilityReferenceCandidate[]>([])
const referenceError = ref('')
const selectedStationId = ref<number | null>(null)
const keyword = ref('')
const loading = ref(false)
const error = ref('')
const selectedStation = computed(() => stations.value.find((station) => station.id === selectedStationId.value) ?? null)

async function loadStations() {
  loading.value = true
  error.value = ''
  try {
    stations.value = await getStations(keyword.value)
    if (stations.value.length && !stations.value.some((station) => station.id === selectedStationId.value)) {
      selectedStationId.value = stations.value[0].id
    }
  } catch {
    error.value = '无法连接后端服务。请确认 MySQL 和 Spring Boot 已启动。'
  } finally {
    loading.value = false
  }
}

async function loadFacilities(stationId: number) {
  const [facilityResult, candidateResult] = await Promise.allSettled([
    getStationFacilities(stationId),
    getStationFacilityCandidates(stationId),
  ])
  if (facilityResult.status === 'fulfilled') {
    facilities.value = facilityResult.value
  } else {
    facilities.value = []
    error.value = '厕所信息加载失败，请检查后端接口。'
  }
  if (candidateResult.status === 'fulfilled') {
    referenceCandidates.value = candidateResult.value
    referenceError.value = ''
  } else {
    referenceCandidates.value = []
    referenceError.value = '历史参考资料尚未加载。请确认已执行数据库迁移 005 并重启后端。'
  }
}

function candidateTypeLabel(type: string) {
  const labels: Record<string, string> = {
    STATION_TOILET: '车站卫生间候选',
    OUTSIDE_PUBLIC_TOILET: '站外市政公共卫生间候选',
    OUTSIDE_COMMERCIAL_TOILET: '站外商业场所卫生间候选',
    MOTHER_BABY_ROOM: '母婴室候选',
    UNCLASSIFIED_MIXED: '混合设施描述（待分类）',
  }
  return labels[type] || '设施候选（待分类）'
}

function openAmapNavigation(facility: Facility) {
  if (!facility.hasVerifiedNavigationTarget || facility.targetLongitude == null || facility.targetLatitude == null) {
    window.alert('该设施暂时没有经过核实的导航目标。请使用站内指引，或等待数据核实。')
    return
  }
  const url = new URL('https://uri.amap.com/navigation')
  url.searchParams.set('from', '')
  url.searchParams.set('to', `${facility.targetLongitude},${facility.targetLatitude},${facility.targetName ?? facility.facilityName}`)
  url.searchParams.set('mode', 'walk')
  url.searchParams.set('src', 'metro2_toilet_finder')
  url.searchParams.set('coordinate', 'gaode')
  url.searchParams.set('callnative', '1')
  window.location.href = url.toString()
}

watch(selectedStationId, async (id) => {
  if (id !== null) await loadFacilities(id)
})
onMounted(loadStations)
</script>

<template>
  <main class="app-page">
    <nav class="view-switch" aria-label="主导航">
      <button :class="{ active: activeView === 'finder' }" @click="activeView = 'finder'">乘客查询</button>
      <button :class="{ active: activeView === 'admin' }" @click="activeView = 'admin'">数据审核后台</button>
    </nav>

    <template v-if="activeView === 'finder'">
      <header class="hero">
        <div class="eyebrow">GUANGZHOU METRO · LINE 2</div>
        <h1>地铁厕所查询</h1>
        <p>先找到设施信息，再选择地图导航或站内指引。</p>
        <div class="scope-note">当前为开发版：未核实的厕所资料不会作为正式设施展示或导航。</div>
      </header>
      <section class="content-grid">
        <div class="panel station-panel">
          <div class="section-heading"><div><h2>选择地铁站</h2><p>广州地铁2号线 · 站点候选清单</p></div><span class="count">{{ stations.length }}站</span></div>
          <input v-model="keyword" class="search-input" placeholder="搜索站点名称" @input="loadStations" />
          <div v-if="error" class="error-message">{{ error }}</div>
          <div v-if="loading" class="empty-state">正在加载站点……</div>
          <div v-else class="station-list">
            <button v-for="station in stations" :key="station.id" class="station-item" :class="{ active: selectedStationId === station.id }" @click="selectedStationId = station.id">
              <span class="station-order">{{ String(station.stationOrder).padStart(2, '0') }}</span><span class="station-name">{{ station.stationName }}</span><span class="pending-tag">待核实</span>
            </button>
          </div>
        </div>
        <div class="main-column">
          <section class="panel facility-panel">
            <div class="section-heading"><div><h2>{{ selectedStation?.stationName ?? '站点设施' }}</h2><p>已实地核实并发布的厕所设施</p></div><span class="count">{{ facilities.length }}项</span></div>
            <div v-if="!facilities.length" class="empty-state"><div class="empty-icon">⌕</div><strong>暂时没有已核实并发布的厕所资料</strong><span>这不代表该站没有厕所。下方会展示历史公开资料候选，供核实使用。</span></div>
            <article v-for="facility in facilities" :key="facility.id" class="facility-card">
              <div class="facility-main"><div><h3>{{ facility.facilityName }}</h3><p>{{ facility.locationDesc || '具体位置待核实' }}</p></div><span class="verified-tag">已核实</span></div>
              <div class="facility-meta"><span>母婴室：{{ facility.hasMotherBaby === null ? '未知' : facility.hasMotherBaby ? '有' : '无' }}</span><span>付费区：{{ facility.paidAreaStatus === 'UNKNOWN' ? '未知' : facility.paidAreaStatus }}</span></div>
              <button class="primary-button" :disabled="!facility.hasVerifiedNavigationTarget" @click="openAmapNavigation(facility)">打开高德导航</button>
            </article>
          </section>
          <section class="panel candidate-panel">
            <div class="section-heading"><div><h2>历史公开资料参考</h2><p>广州地铁2025年1月《卫生间、母婴室和AED信息》</p></div><span class="count">{{ referenceCandidates.length }}条候选</span></div>
            <div class="reference-warning">以下是历史公开资料转录记录，不代表当前设施状态。未经实地核实，不可作为正式设施或高德导航目标。</div>
            <div v-if="referenceError" class="empty-state">{{ referenceError }}</div>
            <div v-else-if="!referenceCandidates.length" class="empty-state">该站暂无历史候选记录，仍需通过其他公开来源或实地调查补充。</div>
            <article v-for="candidate in referenceCandidates" :key="candidate.candidateCode" class="candidate-card">
              <div class="candidate-heading"><strong>{{ candidate.candidateName }}</strong><span class="pending-tag">待实地核实</span></div>
              <div class="candidate-type">{{ candidateTypeLabel(candidate.candidateType) }} · {{ candidate.sourceDocumentDate }}</div>
              <p>{{ candidate.locationDesc }}</p>
              <small>{{ candidate.sourceLegend || '原始资料图例待复核' }}</small>
              <div class="candidate-source"><a :href="candidate.sourceUrl" target="_blank" rel="noreferrer">查看广州地铁公开原文</a><span>PDF第{{ candidate.sourcePdfPageIndex + 1 }}页</span></div>
            </article>
          </section>
          <section class="panel map-panel"><div class="section-heading"><div><h2>地图位置</h2><p>仅显示已核实的厕所导航目标</p></div></div><ToiletMap :facilities="facilities" /></section>
        </div>
      </section>
      <footer>数据状态透明 · 未核实信息不作为导航目标 · 广州地铁2号线</footer>
    </template>

    <AdminReviewPanel v-else />
  </main>
</template>
