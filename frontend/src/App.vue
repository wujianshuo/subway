<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import ToiletMap from './components/ToiletMap.vue'
import AdminConsole from './components/AdminConsole.vue'
import RouteGuide from './components/RouteGuide.vue'
import FeedbackForm from './components/FeedbackForm.vue'
import LineMapPanel from './components/LineMapPanel.vue'
import QRCode from 'qrcode'
import {
  getCandidateAccess, getCancelable, getFacilityDetail, getStationFacilities,
  getStationFacilityCandidates, getStationDetail, isCanceled, errorMessage,
} from './services/api'
import { getAccessAddresses, type AccessAddress } from './services/api'
import {
  amapH5RouteUrl, amapNavigationUrl, debounce, facilityTypeLabel, formatDateTime,
  navigationDecision, operatingLabel, paidAreaLabel, triLabel,
} from './utils/display'
import type {
  CandidateAccess, Facility, FacilityDetail, FacilityReferenceCandidate, Station, StationDetail,
} from './types'

const activeView = ref<'finder' | 'line-map' | 'admin'>('finder')
const accessAddresses = ref<AccessAddress[]>([])
const qrData = ref('')
const accessPort = window.location.port || '5173'
const stations = ref<Station[]>([])
const facilities = ref<Facility[]>([])
const candidates = ref<FacilityReferenceCandidate[]>([])
const candidateAccess = ref<CandidateAccess | null>(null)
const stationDetail = ref<StationDetail | null>(null)
const detail = ref<FacilityDetail | null>(null)
const selectedStationId = ref<number | null>(null)
const selectedFacilityId = ref<number | null>(null)
const keyword = ref('')
const loading = ref(false)
const detailLoading = ref(false)
const error = ref('')
const navHint = ref('')
const previewPhoto = ref('')

let stationRequest: { cancel: () => void } | null = null

const selectedStation = computed(() => stations.value.find((item) => item.id === selectedStationId.value) ?? null)
const routeCount = computed(() => detail.value?.routes.length ?? 0)
const nav = computed(() => navigationDecision(detail.value, routeCount.value))
const primaryTarget = computed(() => {
  const targets = detail.value?.navigationTargets ?? []
  return targets.length ? targets[0] : null
})

async function loadStations() {
  loading.value = true
  error.value = ''
  if (stationRequest) stationRequest.cancel()
  const handle = getCancelable<Station[]>('/stations', keyword.value ? { q: keyword.value } : undefined)
  stationRequest = handle
  try {
    stations.value = await handle.promise
    if (stations.value.length && !stations.value.some((item) => item.id === selectedStationId.value)) {
      selectedStationId.value = stations.value[0].id
    }
    if (!stations.value.length) error.value = '没有匹配的车站，可换站名或编号再试。'
  } catch (cause) {
    if (!isCanceled(cause)) error.value = errorMessage(cause, '无法连接后端服务。请确认 MySQL 和 Spring Boot 已启动。')
  } finally {
    if (stationRequest === handle) {
      stationRequest = null
      loading.value = false
    }
  }
}

const debouncedSearch = debounce(loadStations, 300)

async function loadStationData(stationId: number) {
  selectedFacilityId.value = null
  detail.value = null
  const [stationResult, facilityResult, candidateResult, accessResult] = await Promise.allSettled([
    getStationDetail(stationId),
    getStationFacilities(stationId),
    getStationFacilityCandidates(stationId),
    getCandidateAccess(stationId),
  ])
  stationDetail.value = stationResult.status === 'fulfilled' ? stationResult.value : null
  facilities.value = facilityResult.status === 'fulfilled' ? facilityResult.value : []
  candidates.value = candidateResult.status === 'fulfilled' ? candidateResult.value : []
  candidateAccess.value = accessResult.status === 'fulfilled' ? accessResult.value : null
}

async function openFacility(facilityId: number) {
  detailLoading.value = true
  selectedFacilityId.value = facilityId
  navHint.value = ''
  try {
    detail.value = await getFacilityDetail(facilityId)
  } catch (cause) {
    detail.value = null
    navHint.value = errorMessage(cause, '设施详情加载失败。')
  } finally {
    detailLoading.value = false
  }
}

/** 未核实时返回 null，由模板显示“未核实”，不默认显示“无”。 */
function triFromCode(value: string | null, yes = '有', no = '无'): string | null {
  if (value === 'YES') return yes
  if (value === 'NO') return no
  return null
}

/**
 * 打开高德导航。起点固定用所选地铁站坐标，与网页步行路线同一组数字；
 * 不写 from 时高德会用手机当前位置起算，会出现两条不同的路线。
 */
function openNavigation(kind: 'app' | 'h5') {
  const target = primaryTarget.value
  if (!target) {
    navHint.value = '该设施没有核实坐标，不能把车站中心点当作厕所位置导航。请按站内路线指引行走。'
    return
  }
  const payload = { longitude: Number(target.longitude), latitude: Number(target.latitude), name: detail.value?.facilityName }
  const station = selectedStation.value
  const origin = station && station.longitude !== null && station.latitude !== null
    ? { longitude: Number(station.longitude), latitude: Number(station.latitude), name: station.stationName }
    : null
  if (kind === 'app') {
    window.location.href = amapNavigationUrl(payload, origin)
    window.setTimeout(() => { navHint.value = '如果没有唤起高德 APP，请使用网页步行导航或站内路线。' }, 1500)
  } else {
    window.open(amapH5RouteUrl(payload, origin), '_blank', 'noopener')
  }
}

watch(selectedStationId, async (id) => {
  if (id !== null) await loadStationData(id)
})
async function loadAccess() {
  try {
    const list = await getAccessAddresses()
    accessAddresses.value = list
    const primary = list.find((item) => !item.hotspot) || list[0]
    if (primary) {
      qrData.value = await QRCode.toDataURL('http://' + primary.ip + ':' + accessPort + '/', { width: 132, margin: 1 })
    }
  } catch {
    // lan address unavailable
  }
}

onMounted(() => { loadStations(); loadAccess() })
onBeforeUnmount(() => { if (stationRequest) stationRequest.cancel() })
</script>

<template>
  <main class="app-page">
    <nav class="view-switch" aria-label="主导航">
      <button :class="{ active: activeView === 'finder' }" @click="activeView = 'finder'">乘客查询</button>
      <button :class="{ active: activeView === 'admin' }" @click="activeView = 'admin'">管理后台</button>
      <button :class="{ active: activeView === 'line-map' }" @click="activeView = 'line-map'">线路地图</button>
    </nav>

    <template v-if="activeView === 'finder'">
      <header class="hero">
        <div class="eyebrow">GUANGZHOU METRO · LINE 2</div>
        <h1>地铁厕所查询</h1>
        <p>选择车站 → 查看设施 → 地图导航，或按站内照片路线行走。</p>
        <div class="scope-note">未核实的资料不会作为正式设施展示，也不会生成导航目标。</div>
      </header>

      <section class="content-grid">
        <div class="panel station-panel">
          <div class="section-heading">
            <div><h2>选择地铁站</h2><p>广州地铁2号线 · {{ stations.length }} 站</p></div>
          </div>
          <input v-model="keyword" class="search-input" placeholder="搜索站名、编号" @input="debouncedSearch" />
          <div v-if="loading" class="empty-state">正在加载车站……</div>
          <div v-else-if="error && !stations.length" class="error-message">{{ error }}</div>
          <ol v-else class="station-list">
            <li v-for="station in stations" :key="station.id">
              <button class="station-item" :class="{ active: selectedStationId === station.id }"
                @click="selectedStationId = station.id">
                <span class="station-order">{{ String(station.stationOrder).padStart(2, '0') }}</span>
                <span class="station-name">{{ station.stationName }}</span>
                <span class="pending-tag">{{ station.dataStatus === 'VERIFIED' ? '已核实' : '待核实' }}</span>
              </button>
            </li>
          </ol>

          <div v-if="stationDetail" class="station-summary">
            <h3>{{ stationDetail.stationName }} 数据情况</h3>
            <p><span>已核实设施</span><strong>{{ stationDetail.verifiedFacilityCount }}</strong></p>
            <p><span>已发布路线</span><strong>{{ stationDetail.publishedRouteCount }}</strong></p>
            <p><span>历史资料候选</span><strong>{{ stationDetail.historicalCandidateCount }}</strong></p>
            <p><span>站点坐标</span><strong>{{ stationDetail.coordinateVerified ? '已核实' : '待核实' }}</strong></p>
            <p v-if="stationDetail.transferLines" class="muted">换乘：{{ stationDetail.transferLines }}</p>
          </div>
        </div>

        <div class="main-column">
          <section class="panel facility-panel">
            <div class="section-heading">
              <div><h2>{{ selectedStation?.stationName ?? '车站设施' }}</h2><p>已实地核实并发布的设施</p></div>
              <span class="count">{{ facilities.length }} 项</span>
            </div>
            <div v-if="!facilities.length" class="empty-state">
              <div class="empty-icon">⌕</div>
              <strong>该站暂无已核实发布的厕所资料</strong>
              <span>这不代表该站没有厕所。可参考下方历史资料，或提交纠错帮助补充。</span>
            </div>
            <article v-for="facility in facilities" :key="facility.id" class="facility-card"
              :class="{ picked: selectedFacilityId === facility.id }">
              <div class="facility-main">
                <div>
                  <h3>{{ facility.facilityName }}</h3>
                  <p>{{ facility.locationDesc || '具体位置未记录' }}</p>
                </div>
                <span class="verified-tag">已核实</span>
              </div>
              <div class="facility-meta">
                <span>类型：{{ facilityTypeLabel(facility.facilityType) }}</span>
                <span>母婴室：{{ triLabel(facility.hasMotherBaby) }}</span>
                <span>付费区：{{ paidAreaLabel(facility.paidAreaStatus) }}</span>
              </div>
              <button class="primary-button" @click="openFacility(facility.id)">查看位置与站内路线</button>
            </article>
          </section>

          <section v-if="selectedFacilityId !== null || navHint" class="panel detail-panel">
            <div class="section-heading">
              <div><h2>设施详情与导航</h2><p>没有核实的信息一律标注“未核实”</p></div>
              <button v-if="detail" class="ghost-button" @click="selectedFacilityId = null; detail = null">收起</button>
            </div>
            <div v-if="detailLoading" class="empty-state">正在加载设施详情……</div>
            <div v-else-if="!detail" class="empty-state">{{ navHint || '请从上方选择一项已核实设施。' }}</div>
            <template v-else>
              <div class="detail-grid">
                <div><span>厕所名称</span><strong>{{ detail.facilityName }}</strong></div>
                <div><span>所属车站</span><strong>{{ detail.stationName }}（第{{ detail.stationOrder }}站）</strong></div>
                <div><span>设施类型</span><strong>{{ facilityTypeLabel(detail.facilityType) }}</strong></div>
                <div><span>具体位置</span><strong>{{ detail.locationDesc || '未核实' }}</strong></div>
                <div><span>所在楼层</span><strong>{{ detail.floorDesc || '未核实' }}</strong></div>
                <div><span>是否站内</span><strong>{{ triFromCode(detail.inStation, '站内', '站外') ?? '未核实' }}</strong></div>
                <div><span>付费区</span><strong>{{ paidAreaLabel(detail.paidAreaStatus) }}</strong></div>
                <div><span>最近出口</span><strong>{{ detail.exitNo || '未核实' }}</strong></div>
                <div><span>男厕设施</span><strong>{{ detail.maleFacilityDesc || '未核实' }}</strong></div>
                <div><span>女厕设施</span><strong>{{ detail.femaleFacilityDesc || '未核实' }}</strong></div>
                <div><span>母婴室</span><strong>{{ triFromCode(detail.hasMotherBaby) ?? '未核实' }}</strong></div>
                <div><span>母婴室位置</span><strong>{{ detail.motherBabyLocationDesc || '未核实' }}</strong></div>
                <div><span>无障碍设施</span><strong>{{ triFromCode(detail.hasAccessibleFacility) ?? '未核实' }}</strong></div>
                <div><span>开放状态</span><strong>{{ operatingLabel(detail.operatingStatus) }}</strong></div>
                <div><span>开放时间</span><strong>{{ detail.openTimeDesc || '未核实' }}</strong></div>
                <div><span>最近核实</span><strong>{{ formatDateTime(detail.lastVerifiedAt) }}</strong></div>
              </div>

              <div class="nav-block" :class="'nav-' + nav.mode">
                <strong>{{ nav.label }}</strong>
                <p>{{ nav.hint }}</p>
                <div class="nav-actions">
                  <button class="primary-button" :disabled="nav.mode === 'NONE' || nav.mode === 'ROUTE_ONLY'"
                    @click="openNavigation('app')">唤起高德 APP</button>
                  <button class="secondary-button" :disabled="nav.mode === 'NONE' || nav.mode === 'ROUTE_ONLY'"
                    @click="openNavigation('h5')">网页步行导航</button>
                </div>
                <p v-if="navHint" class="admin-notice">{{ navHint }}</p>
                <p v-if="detail.navigationTargets.length" class="muted">
                  导航目标：{{ detail.navigationTargets[0].targetName }}
                  （{{ detail.navigationTargets[0].targetType }} · {{ detail.navigationTargets[0].coordinateSystem }}）
                </p>
              </div>

              <div class="route-block">
                <h3>站内照片与文字路线</h3>
                <RouteGuide :routes="detail.routes" @preview="previewPhoto = $event" />
              </div>

              <FeedbackForm :station-id="detail.stationId" :station-name="detail.stationName"
                :facility-id="detail.id" :facility-name="detail.facilityName" />
            </template>
          </section>

          <section class="panel candidate-panel">
            <div class="section-heading">
              <div><h2>历史公开资料参考</h2><p>仅供核实线索，不代表当前状态</p></div>
              <span class="count">{{ candidates.length }} 条可见</span>
            </div>
            <div v-if="candidates.length" class="reference-warning">
              以下为历史公开资料转录，未经实地核实，不能作为正式设施或导航目标。
            </div>
            <div v-else-if="candidateAccess && candidateAccess.restricted > 0" class="reference-warning">
              {{ candidateAccess.message || '该站历史资料来源尚未确认对外展示许可，仅可在管理后台查阅。' }}
            </div>
            <div v-else class="empty-state">该站暂无可展示的历史资料候选，需通过其他获准来源或实地调查补充。</div>
            <article v-for="item in candidates" :key="item.candidateCode" class="candidate-card">
              <div class="candidate-heading"><strong>{{ item.candidateName }}</strong><span class="pending-tag">待实地核实</span></div>
              <div class="candidate-type">{{ facilityTypeLabel(item.candidateType) }} · {{ item.sourceDocumentDate }}</div>
              <p>{{ item.locationDesc }}</p>
              <small>{{ item.sourceLegend || '原始资料图例待复核' }}</small>
              <div class="candidate-source">
                <a v-if="item.sourceUrl" :href="item.sourceUrl" target="_blank" rel="noreferrer">查看来源原文</a>
                <span>PDF第{{ item.sourcePdfPageIndex + 1 }}页</span>
              </div>
            </article>
          </section>

          <section class="panel map-panel">
            <div class="section-heading"><div><h2>地图位置</h2><p>仅显示已核实的导航目标</p></div></div>
            <ToiletMap :facilities="facilities" :selected-station="selectedStation" />
          </section>

          <section v-if="selectedStationId" class="panel">
            <FeedbackForm :station-id="selectedStationId" :station-name="selectedStation?.stationName ?? ''" />
          </section>
        </div>
      </section>

      <footer>数据状态透明 · 未核实信息不作为导航目标 · 广州地铁2号线</footer>

      <div v-if="previewPhoto" class="photo-mask" @click="previewPhoto = ''">
        <img :src="previewPhoto" alt="现场照片大图" />
        <span>点击任意位置关闭</span>
      </div>
    </template>

    <LineMapPanel v-else-if="activeView === 'line-map'" :stations="stations" :selected-station-id="selectedStationId" @select-station="selectedStationId = $event" />

    <section v-if="qrData && activeView !== 'admin'" class="phone-access">
      <img :src="qrData" alt="手机扫码打开" class="phone-qr" />
      <div class="phone-access-text">
        <strong>手机扫码打开</strong>
        <p>手机与电脑连同一个 WiFi 后扫码即可；扫不开就试下面另一个地址。</p>
        <code v-for="addr in accessAddresses" :key="addr.ip">
          {{ addr.hotspot ? '移动热点：' : '局域网：' }}http://{{ addr.ip }}:{{ accessPort }}/
        </code>
      </div>
    </section>

    <AdminConsole v-if="activeView === 'admin'" />
  </main>
</template>
