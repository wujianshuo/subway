<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AMapLoader from '@amap/amap-jsapi-loader'
import { getNearbyToilets, requestGuidance } from '../services/api'
import { haversineMeters, locateUser, searchNearbyToilets, type BrowserPoi } from '../services/amapBrowser'
import type { Station } from '../types'
import type { NearbyToilets, RouteStep } from '../types/nearby'

declare global { interface Window { _AMapSecurityConfig?: { securityJsCode: string } } }

const props = defineProps<{ stations: Station[]; selectedStationId: number | null }>()
const emit = defineEmits<{ (event: 'select-station', stationId: number): void }>()

const mapElement = ref<HTMLDivElement | null>(null)
const mapError = ref('')
const mapReady = ref(false)
const nearby = ref<NearbyToilets | null>(null)
const nearbyLoading = ref(false)
const nearbyError = ref('')
const outsideList = ref<BrowserPoi[]>([])
const outsideSource = ref('')
const routeSteps = ref<RouteStep[]>([])
const routeSummary = ref('')
const routeTarget = ref('')
const routeError = ref('')
interface ToiletEntry {
  key: string
  name: string
  address: string
  scope: string
  scopeLabel: string
  scopeBasis: string
  longitude: number | null
  latitude: number | null
  distance: number | null
  origin: string
  genders: string[]
  media: { assetId: number; caption: string | null; url: string; sourceNote?: string; license?: string; artist?: string; pageUrl?: string }[]
}

const entries = ref<ToiletEntry[]>([])
const reference = ref<[number, number] | null>(null)
const positionNote = ref('')
const positionSource = ref('')
const expandedKey = ref('')
const guidanceText = ref('')
const manualGuide = ref('')
const guidanceBy = ref('')
const guidanceBusy = ref(false)

let mapInstance: any = null
let AMapRef: any = null
let walking: any = null
let stationOverlays: any[] = []
let toiletMarkers: any[] = []
let lineOverlay: any = null
let radiusCircle: any = null
let lastLoadedStation: number | null = null

/** JS API 2.0 的步行插件要显式 plugin() 加载，实例方法名是 search 而不是 route。 */
async function ensureWalking() {
  if (walking) return true
  if (!AMapRef || !mapInstance) return false
  await new Promise<void>((resolve) => AMapRef.plugin('AMap.Walking', () => resolve()))
  const instance = new AMapRef.Walking({ map: mapInstance, hideMarkers: true, panel: false })
  walking = typeof instance.search === 'function' ? instance : null
  return walking !== null
}

function coordinates(station: Station) {
  if (station.longitude === null || station.latitude === null) return null
  return [Number(station.longitude), Number(station.latitude)] as [number, number]
}

async function initMap() {
  const key = import.meta.env.VITE_AMAP_WEB_KEY
  const securityCode = import.meta.env.VITE_AMAP_SECURITY_CODE
  if (!key || !securityCode) {
    mapError.value = '尚未配置高德地图 Key / 安全密钥，请检查 frontend/.env.local。'
    return
  }
  try {
    window._AMapSecurityConfig = { securityJsCode: securityCode }
    AMapRef = await AMapLoader.load({
      key,
      version: '2.0',
      plugins: ['AMap.Walking', 'AMap.Scale', 'AMap.ToolBar'],
    })
    if (!mapElement.value) return
    mapInstance = new AMapRef.Map(mapElement.value, { zoom: 10, center: [113.2644, 23.1291], viewMode: '2D' })
    mapInstance.addControl(new AMapRef.Scale())
    mapInstance.addControl(new AMapRef.ToolBar({ position: 'RB' }))
    await ensureWalking()
  if (import.meta.env.DEV) {
    (window as unknown as Record<string, unknown>).__metro2Map = mapInstance
  }

    mapInstance.on('dragstart', clearRecenter)
    mapInstance.on('movestart', clearRecenter)
    mapInstance.on('dragend', scheduleRecenter)
    mapInstance.on('zoomend', scheduleRecenter)
    mapInstance.on('moveend', scheduleRecenter)
    mapReady.value = true
    renderLine()
    if (props.selectedStationId !== null) await loadNearby(props.selectedStationId)
  } catch (error) {
    mapError.value = error instanceof Error ? error.message : '高德地图加载失败'
  }
}

function removeOverlays(list: any[]) {
  if (mapInstance) list.forEach((overlay) => mapInstance.remove(overlay))
  return [] as any[]
}

/** 沿途站点：按站序连线并逐个打点；坐标未入库时给出明确提示。 */
function renderLine() {
  if (!mapInstance || !AMapRef) return
  stationOverlays = removeOverlays(stationOverlays)
  if (lineOverlay) { mapInstance.remove(lineOverlay); lineOverlay = null }
  const usable = props.stations.filter((station) => coordinates(station) !== null)
  if (usable.length < 2) {
    outsideList.value = []
    toiletMarkers = removeOverlays(toiletMarkers)
    if (radiusCircle) { mapInstance.remove(radiusCircle); radiusCircle = null }
    mapError.value = '还没有站点坐标。到「数据审核后台」用浏览器端高德解析 24 站坐标并写入，然后刷新本页。'
    return
  }
  mapError.value = ''
  const path = usable.map((station) => coordinates(station) as [number, number])
  lineOverlay = new AMapRef.Polyline({
    path,
    strokeColor: '#1f6fb2',
    strokeWeight: 6,
    strokeOpacity: 0.85,
    showArrow: true,
    lineJoin: 'round',
    bubble: true,
  })
  mapInstance.add(lineOverlay)
  usable.forEach((station) => {
    const point = coordinates(station) as [number, number]
    const active = station.id === props.selectedStationId
    const marker = new AMapRef.Marker({
      position: point,
      offset: new AMapRef.Pixel(active ? -11 : -8, active ? -11 : -8),
      title: station.stationName,
      content: '<div class="station-pin' + (active ? ' active' : '') + '"></div>',
    })
    const label = new AMapRef.Text({
      text: station.stationName,
      position: point,
      offset: new AMapRef.Pixel(12, -6),
      style: { background: 'transparent', border: 'none', color: '#1d3f5c', fontSize: '11px', padding: '0', whiteSpace: 'nowrap' },
    })
    marker.on('click', () => emit('select-station', station.id))
    mapInstance.add(marker)
    mapInstance.add(label)
    stationOverlays.push(marker, label)
  })
  const anchor = stationCenter()
  if (anchor) {
    mapInstance.setZoomAndCenter(14, anchor)
  } else {
    mapInstance.setFitView(null, false, [40, 60, 40, 60])
  }
}

async function loadNearby(stationId: number) {
  if (!mapInstance || !AMapRef) return
  if (lastLoadedStation === stationId && nearby.value) return
  nearbyLoading.value = true
  nearbyError.value = ''
  resetRoute()
  try {
    nearby.value = await getNearbyToilets(stationId, 500)
    lastLoadedStation = stationId
    await resolveOutside()
    await ensureReference()
    buildEntries()
    renderNearby()
  } catch (error) {
    nearby.value = null
    nearbyError.value = error instanceof Error ? error.message : '周边厕所检索失败。'
  } finally {
    nearbyLoading.value = false
  }
}

/** 站外厕所来源优先级：后端高德 Web服务 → 前端高德 JS API。 */
async function resolveOutside() {
  const data = nearby.value
  if (!data) return
  const center = [Number(data.station.longitude), Number(data.station.latitude)] as [number, number]
  if (data.outsideSource === 'AMAP_WEB_SERVICE' && data.outsideAmapPois.length) {
    outsideList.value = data.outsideAmapPois.map((poi) => ({
      amapId: poi.amapId,
      name: poi.name,
      address: poi.address,
      longitude: Number(poi.longitude),
      latitude: Number(poi.latitude),
      distanceMeters: Math.round(Number(poi.distanceMeters || 0)),
      typeCode: poi.typeCode,
      typeName: poi.typeName,
      poiKind: poi.poiKind,
    }))
    outsideSource.value = '后端高德 Web服务'
    return
  }
  try {
    outsideList.value = await searchNearbyToilets(center, data.radiusMeters)
    outsideSource.value = '前端高德 JS API'
  } catch (error) {
    outsideList.value = []
    outsideSource.value = error instanceof Error ? '检索失败：' + error.message : '检索失败'
  }
}

function renderNearby() {
  if (!mapInstance || !AMapRef || !nearby.value) return
  toiletMarkers = removeOverlays(toiletMarkers)
  if (radiusCircle) { mapInstance.remove(radiusCircle); radiusCircle = null }
  const center = [Number(nearby.value.station.longitude), Number(nearby.value.station.latitude)]
  radiusCircle = new AMapRef.Circle({
    center,
    radius: nearby.value.radiusMeters,
    strokeColor: '#2f855a',
    strokeWeight: 1.5,
    strokeOpacity: 0.7,
    fillColor: '#2f855a',
    fillOpacity: 0.07,
  })
  mapInstance.add(radiusCircle)
  filteredEntries.value.forEach((item) => {
    if (item.longitude === null || item.latitude === null) return
    const point = [item.longitude, item.latitude] as [number, number]
    const inStation = item.scope === 'IN_STATION'
    const marker = new AMapRef.Marker({
      position: point,
      offset: new AMapRef.Pixel(-16, -11),
      title: item.name + '（' + item.scopeLabel + '）',
      content: '<div class="toilet-pin ' + (inStation ? 'in' : 'out') + (expandedKey.value === item.key ? ' active' : '') + '">' + (item.distance === null ? '站' : item.distance + 'm') + '</div>',
    })
    marker.on('click', () => toggleEntry(item))
    mapInstance.add(marker)
    toiletMarkers.push(marker)
  })
  const anchorPoint = stationCenter()
  if (anchorPoint) mapInstance.setZoomAndCenter(15, anchorPoint)
}

type GenderTab = 'ALL' | 'MEN' | 'WOMEN' | 'ACCESSIBLE' | 'NURSING'

const genderTabs: { key: GenderTab; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'MEN', label: '男厕' },
  { key: 'WOMEN', label: '女厕' },
  { key: 'ACCESSIBLE', label: '无障碍/第三' },
  { key: 'NURSING', label: '母婴室' },
]

const activeTab = ref<GenderTab>('ALL')

function genderTags(name: string, address: string, extra: string | null) {
  const haystack = (name + ' ' + address + ' ' + (extra || '')).toLowerCase()
  const tags: string[] = []
  if (extra === 'MALE' || haystack.indexOf('男') >= 0) tags.push('MEN')
  if (extra === 'FEMALE' || haystack.indexOf('女') >= 0) tags.push('WOMEN')
  if (haystack.indexOf('无障碍') >= 0 || haystack.indexOf('第三卫生间') >= 0 || haystack.indexOf('家庭卫生间') >= 0) tags.push('ACCESSIBLE')
  if (haystack.indexOf('母婴') >= 0 || haystack.indexOf('哺乳') >= 0 || haystack.indexOf('换洗') >= 0) tags.push('NURSING')
  if (!tags.length) tags.push('UNISEX')
  return tags
}

function matchesTab(item: ToiletEntry, tab: GenderTab) {
  if (tab === 'ALL') return true
  return item.genders.includes(tab) || item.genders.includes('UNISEX')
}

const filteredEntries = computed(() => entries.value.filter((item) => matchesTab(item, activeTab.value)))

function tabCount(tab: GenderTab) {
  return entries.value.filter((item) => matchesTab(item, tab)).length
}

function selectTab(tab: GenderTab) {
  activeTab.value = tab
  renderNearby()
}

let recenterTimer: number | null = null
const centerLocked = ref(true)
const centerHint = ref('')

function stationCenter(): [number, number] | null {
  const data = nearby.value
  if (data && data.station.longitude && data.station.latitude) {
    return [Number(data.station.longitude), Number(data.station.latitude)]
  }
  const station = props.stations.find((item) => item.id === props.selectedStationId)
  return station ? coordinates(station) : null
}

function clearRecenter() {
  if (recenterTimer !== null) {
    window.clearTimeout(recenterTimer)
    recenterTimer = null
  }
}

/** 中心锁定：拖拽或缩放使中心偏离站点超过 25 米时，3 秒后自动回到站点中心（保持当前缩放）。 */
function scheduleRecenter() {
  if (!centerLocked.value) return
  clearRecenter()
  recenterTimer = window.setTimeout(() => {
    recenterTimer = null
    const center = stationCenter()
    if (!center || !mapInstance) return
    const current = mapInstance.getCenter()
    const point: [number, number] = [Number(current.getLng()), Number(current.getLat())]
    if (haversineMeters(point, center) > 25) {
      mapInstance.setCenter(center)
      centerHint.value = '地图已自动回到所选站点中心。'
    }
  }, 3000)
}

function toggleCenterLock() {
  centerLocked.value = !centerLocked.value
  if (!centerLocked.value) {
    clearRecenter()
    centerHint.value = '已暂停中心锁定，地图可自由拖动。'
  } else {
    centerHint.value = '中心锁定已开启。'
    scheduleRecenter()
  }
}

function clientScope(item: BrowserPoi) {
  const haystack = item.name + ' ' + item.address
  if (haystack.indexOf('站台') >= 0 || haystack.indexOf('站厅') >= 0 || haystack.indexOf('付费区') >= 0) {
    return { scope: 'SUSPECTED_IN_STATION', label: '疑似站内（待确认）', basis: '名称或地址含站内关键词，需人工确认' }
  }
  return { scope: 'OUTSIDE_STATION', label: '站外', basis: '高德兴趣点位于站外建筑或道路' }
}

async function ensureReference() {
  const data = nearby.value
  if (!data) return
  const stationPoint = [Number(data.station.longitude), Number(data.station.latitude)] as [number, number]
  const result = await locateUser(stationPoint)
  if (result.source === 'GPS') {
    const gap = result.position ? Math.round(haversineMeters(stationPoint, result.position)) : 0
    if (gap > 5000) {
      reference.value = stationPoint
      positionSource.value = 'FALLBACK'
      positionNote.value = '你的定位离' + data.station.station_name + ' 约 ' + (gap / 1000).toFixed(0) + ' 公里，人不在该站附近，已改按站点位置计算距离。'
      return
    }
    positionNote.value = result.message + '（距该站约 ' + (gap < 1000 ? gap + ' 米' : (gap / 1000).toFixed(1) + ' 公里') + '）'
  } else {
    positionNote.value = result.message
  }
  reference.value = result.position
  positionSource.value = result.source
}

function buildEntries() {
  const data = nearby.value
  if (!data) {
    entries.value = []
    return
  }
  const list: ToiletEntry[] = []
  data.inStationFacilities.forEach((item) => {
    list.push({
      key: 'FACILITY:' + item.facility_id,
      name: item.facility_name,
      address: item.location_desc || item.target_name || '',
      scope: 'IN_STATION',
      scopeLabel: '站内',
      scopeBasis: '库内已实地核实并发布',
      longitude: item.longitude === null ? null : Number(item.longitude),
      latitude: item.latitude === null ? null : Number(item.latitude),
      distance: null,
      origin: '已核实设施',
      genders: genderTags(item.facility_name, String(item.location_desc || ''), item.toilet_gender),
      media: (item.media || []) as ToiletEntry['media'],
    })
  })
  data.historicalCandidates.forEach((item) => {
    const type = String(item.candidate_type)
    const scope = type === 'STATION_TOILET' || type === 'MOTHER_BABY_ROOM' ? 'IN_STATION' : (type.indexOf('OUTSIDE_') === 0 ? 'OUTSIDE_STATION' : 'UNKNOWN')
    list.push({
      key: 'CANDIDATE:' + item.candidate_code,
      name: item.candidate_name,
      address: item.location_desc,
      scope,
      scopeLabel: scope === 'IN_STATION' ? '站内' : (scope === 'OUTSIDE_STATION' ? '站外' : '待确认'),
      scopeBasis: '历史资料类型 ' + type + '，未实地核实',
      longitude: null,
      latitude: null,
      distance: null,
      origin: '2025-01 历史资料',
      genders: genderTags(item.candidate_name, item.location_desc, null),
      media: (item.media || []) as ToiletEntry['media'],
    })
  })
  outsideList.value.forEach((poi) => {
    const judged = clientScope(poi)
    list.push({
      key: 'AMAP:' + poi.amapId,
      name: poi.name,
      address: poi.address,
      scope: judged.scope,
      scopeLabel: judged.label,
      scopeBasis: judged.basis,
      longitude: poi.longitude,
      latitude: poi.latitude,
      distance: null,
      origin: outsideSource.value || '高德参考',
      genders: genderTags(poi.name, poi.address, null),
      media: ((poi as unknown as { media?: ToiletEntry['media'] }).media) || [],
    })
  })
  const ref = reference.value
  list.forEach((item) => {
    if (ref && item.longitude !== null && item.latitude !== null) {
      item.distance = Math.round(haversineMeters(ref, [item.longitude, item.latitude]))
    }
  })
  const rank = (scope: string) => (scope === 'IN_STATION' ? 0 : scope === 'SUSPECTED_IN_STATION' ? 1 : 2)
  list.sort((left, right) => {
    if (rank(left.scope) !== rank(right.scope)) return rank(left.scope) - rank(right.scope)
    const dl = left.distance === null ? Number.MAX_SAFE_INTEGER : left.distance
    const dr = right.distance === null ? Number.MAX_SAFE_INTEGER : right.distance
    return dl - dr
  })
  entries.value = list
}

function scopeClass(scope: string) {
  if (scope === 'IN_STATION') return 'in'
  if (scope === 'SUSPECTED_IN_STATION') return 'suspect'
  if (scope === 'OUTSIDE_STATION') return 'out'
  return 'unknown'
}

function toggleEntry(item: ToiletEntry) {
  if (expandedKey.value === item.key) {
    expandedKey.value = ''
    guidanceText.value = ''
    return
  }
  expandedKey.value = item.key
  guidanceText.value = ''
  guidanceBy.value = ''
  manualGuide.value = ''
  if (item.longitude !== null && item.latitude !== null) {
    planRoute([item.longitude, item.latitude], item.name)
    return
  }
  routeTarget.value = item.name
  routeSteps.value = []
  routeSummary.value = ''
  routeError.value = ''
  manualGuide.value = item.address || item.scopeBasis
}

async function askGuidance(item: ToiletEntry) {
  guidanceBusy.value = true
  guidanceText.value = '正在生成指引……'
  try {
    const result = await requestGuidance({
      stationName: nearby.value ? nearby.value.station.station_name : '',
      toiletName: item.name,
      scopeLabel: item.scopeLabel,
      distanceMeters: item.distance,
      steps: routeSteps.value.map((step) => step.instruction),
    })
    guidanceText.value = result.guidance
    guidanceBy.value = result.generatedBy === 'LLM' ? '大模型生成' : '模板生成'
  } catch (error) {
    guidanceText.value = error instanceof Error ? error.message : '指引生成失败'
    guidanceBy.value = '失败'
  } finally {
    guidanceBusy.value = false
  }
}

function openEntryInAmapApp(item: ToiletEntry) {
  if (item.longitude === null || item.latitude === null) return
  const url = new URL('https://uri.amap.com/navigation')
  url.searchParams.set('to', item.longitude + ',' + item.latitude + ',' + item.name)
  url.searchParams.set('mode', 'walk')
  url.searchParams.set('src', 'metro2_toilet_finder')
  url.searchParams.set('coordinate', 'gaode')
  url.searchParams.set('callnative', '1')
  window.location.href = url.toString()
}


function resetRoute() {
  manualGuide.value = ''
  routeSteps.value = []
  routeSummary.value = ''
  routeTarget.value = ''
  routeError.value = ''
  if (walking) walking.clear()
}

/** 高德步行路线：画线并输出分段文字指引。起点是站点坐标（未实地核实）。 */
async function planRoute(target: [number, number], label: string) {
  const data = nearby.value
  if (!data) return
  routeError.value = ''
  routeTarget.value = label
  routeSummary.value = '正在规划步行路线……'
  const ready = await ensureWalking()
  if (!ready) {
    routeSummary.value = ''
    routeError.value = '步行路线插件不可用，请刷新页面重试，或改用高德APP导航。'
    return
  }
  const start = [Number(data.station.longitude), Number(data.station.latitude)] as [number, number]
  walking.clear()
  walking.search(start, target, (status: string, result: any) => {
    if (status !== 'complete') {
      routeSummary.value = ''
      routeError.value = status === 'no_result'
        ? '没有可走的步行路线。该点位可能是楼宇内部设施，建议进场后看指示牌，或改用高德APP导航。'
        : '步行路线规划失败：' + status
      return
    }
    const route = result?.route || result?.routes?.[0]
    routeSteps.value = ((route?.steps || []) as RouteStep[])
    const total = Number(route?.distance || 0)
    const seconds = Number(route?.time || 0)
    routeSummary.value = total
      ? '全程约 ' + (total >= 1000 ? (total / 1000).toFixed(1) + ' 公里' : Math.round(total) + ' 米')
        + (seconds ? '，步行约 ' + Math.max(1, Math.round(seconds / 60)) + ' 分钟' : '')
      : '路线已生成'
  })
}


watch(() => props.stations, () => renderLine(), { deep: true })
watch(() => props.selectedStationId, async (id) => {
  if (id === null || !mapInstance || !AMapRef) return
  const station = props.stations.find((item) => item.id === id)
  const point = station ? coordinates(station) : null
  if (point) mapInstance.setZoomAndCenter(15, point)
  renderLine()
  await loadNearby(id)
});

onMounted(initMap)
onBeforeUnmount(() => { if (mapInstance) mapInstance.destroy(); mapInstance = null })
</script>

<template>
  <section class="workbench">
    <div class="panel map-col">
      <div class="panel-head">
        <div>
          <h2>{{ nearby ? nearby.station.station_name : '线路地图' }}</h2>
          <p>沿途 24 站 · 点击站点检索 500 米内厕所</p>
        </div>
        <span class="pill">{{ filteredEntries.length }} 个点位</span>
      </div>
      <div class="map-shell">
        <div ref="mapElement" class="map-canvas" />
        <div v-if="mapError" class="map-placeholder"><strong>地图未就绪</strong><span>{{ mapError }}</span></div>
        <div v-else-if="!mapReady" class="map-placeholder">正在加载高德地图……</div>
      </div>
      <p class="map-footnote">站点坐标由高德解析、尚未实地核实；站内厕所不以站点中心点作为导航目标。</p>
    </div>

    <div class="panel list-col">
      <div class="panel-head">
        <div><h2>厕所清单</h2><p>站内优先，组内按距离升序</p></div>
        <span class="pill">{{ filteredEntries.length }}</span>
      </div>

      <div v-if="nearbyLoading" class="state-block">正在检索该站 500 米内的厕所……</div>
      <div v-else-if="nearbyError" class="state-block error">{{ nearbyError }}</div>
      <template v-else-if="nearby">
        <div class="gender-tabs" role="tablist">
          <button
            v-for="tab in genderTabs"
            :key="tab.key"
            class="gender-tab"
            :class="{ active: activeTab === tab.key }"
            role="tab"
            @click="selectTab(tab.key)"
          >{{ tab.label }}<span>{{ tabCount(tab.key) }}</span></button>
        </div>
        <p class="center-hint">
          {{ centerHint || '地图中心已锁定为所选站点，拖动后 3 秒自动回位。' }}
          <button class="link-button" @click="toggleCenterLock">{{ centerLocked ? '暂停锁定' : '开启锁定' }}</button>
        </p>
        <p v-if="positionNote" class="position-note">{{ positionNote }}</p>
        <div v-if="!filteredEntries.length" class="state-block">这个筛选条件下没有点位，换一个标签或相邻站点试试。</div>
        <div v-else class="entry-list">
          <article v-for="item in filteredEntries" :key="item.key" class="entry" :class="{ expanded: expandedKey === item.key }">
            <button class="entry-head" @click="toggleEntry(item)">
              <span class="scope-tag" :class="scopeClass(item.scope)">{{ item.scopeLabel }}</span>
              <span class="entry-main">
                <strong>{{ item.name }}</strong>
                <small>{{ item.address || '位置待确认' }}</small>
              </span>
              <span class="entry-dist">{{ item.distance === null ? '无坐标' : item.distance + ' 米' }}</span>
            </button>
            <div v-if="expandedKey === item.key" class="entry-body">
              <p class="scope-basis">{{ item.scopeBasis }} · 来源 {{ item.origin }}</p>
              <div v-if="routeTarget === item.name && routeSteps.length" class="route-steps">
                <p class="route-total">{{ routeSummary }}</p>
                <ol>
                  <li v-for="(step, index) in routeSteps" :key="index">
                    <span class="step-no">{{ index + 1 }}</span>
                    <span class="step-text">{{ step.instruction }}</span>
                    <span class="step-dist">{{ step.distance >= 1000 ? (step.distance / 1000).toFixed(1) + ' km' : Math.round(step.distance) + ' m' }}</span>
                  </li>
                </ol>
              </div>
              <div v-else-if="manualGuide && routeTarget === item.name" class="manual-guide">
                <strong>站内指引</strong>
                <p>{{ manualGuide }}</p>
                <small>来自历史公开资料，暂无精准坐标；请按描述到站内核对，现场以导向标识为准。</small>
              </div>
              <div v-if="item.media.length" class="media-strip">
                <figure v-for="shot in item.media" :key="shot.assetId">
                  <img :src="shot.url" :alt="shot.caption || item.name" />
                  <figcaption v-if="shot.caption">{{ shot.caption }}</figcaption>
                  <p v-if="shot.license" class="media-attribution">
                    <a v-if="shot.pageUrl" :href="shot.pageUrl" target="_blank" rel="noreferrer">{{ shot.license }}</a>
                    <span v-else>{{ shot.license }}</span>
                    <span v-if="shot.artist"> · {{ shot.artist }}</span>
                  </p>
                </figure>
              </div>
              <p v-else class="fine-print">暂无现场照片。</p>
              <div class="entry-actions">
                <button class="btn-primary" :disabled="guidanceBusy" @click.stop="askGuidance(item)">{{ guidanceBusy ? '生成中…' : 'AI 地图指引' }}</button>
                <button v-if="item.longitude !== null && item.latitude !== null" class="btn-ghost" @click.stop="openEntryInAmapApp(item)">高德APP导航</button>
              </div>
              <div v-if="guidanceText" class="guidance-box">
                <p>{{ guidanceText }}</p>
                <small>来源：{{ guidanceBy }} · 以现场标识为准</small>
              </div>
            </div>
          </article>
        </div>
      </template>
      <div v-else class="state-block">点击上方站点编号，或地图上的站点圆点开始查询。</div>
    </div>
  </section>
</template>
