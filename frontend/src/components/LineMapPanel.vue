<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AMapLoader from '@amap/amap-jsapi-loader'
import { getFacilityDetail, getNearbyToilets, requestGuidance } from '../services/api'
import { amapH5RouteUrl, amapNavigationUrl } from '../utils/display'
import { searchNearbyToilets, wgs84ToGcj02, type BrowserPoi } from '../services/amapBrowser'
import {
  GENDER_TABS,
  groupByCategory,
  matchesTab as matchesTagTab,
  sortGroupItems,
  tagLabels,
  type GenderTab,
} from '../services/facilityTags'
import { BUILDING_CANDIDATE, NOT_NAVIGABLE, POI_REFERENCE_ONLY, canNavigate, eligibilityLabel, precisionNavAllowed, navHint } from '../services/navEligibility'
import {
  NavigationOriginState,
  RECENTER_DELAY_MS,
  RECENTER_TOLERANCE_METERS,
  SEARCH_RADIUS_METERS,
  haversineMeters,
} from '../services/locationModel'
import type { FacilityDetail, Station } from '../types'
import RouteGuide from './RouteGuide.vue'
import FeedbackForm from './FeedbackForm.vue'
import { facilityTypeLabel, formatDateTime, operatingLabel, paidAreaLabel, triStateLabel } from '../utils/display'
import AppIcon from './ui/AppIcon.vue'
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
  /** 距所选地铁站的直线距离，500 米业务边界按这个值判定。 */
  stationMeters: number | null
  /** 距手机定位的直线距离，取不到定位时为 null，页面显示"未获取定位"。 */
  userMeters: number | null
  tags: string[]
  tagsConfirmed: boolean
  navEligibility: string
  origin: string
  media: { assetId: number; caption: string | null; url: string; sourceNote?: string; license?: string; artist?: string; pageUrl?: string }[]
}

const entries = ref<ToiletEntry[]>([])
const originState = new NavigationOriginState()
const positionNote = ref('')
const deviceFix = ref<{ at: number; accuracyMeters: number | null } | null>(null)
const expandedKey = ref('')
const guidanceText = ref('')
const manualGuide = ref('')
const guidanceBy = ref('')
const guidanceBusy = ref(false)
const navHintText = ref('')
const previewPhoto = ref('')

let mapInstance: any = null
let AMapRef: any = null
let walking: any = null
let stationOverlays: any[] = []
let toiletMarkers: any[] = []
let lineOverlay: any = null
let radiusCircle: any = null
let deviceMarker: any = null
let recenterTimer: number | null = null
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

/** 程序化改中心时挡住 moveend，避免地图自己把自己标记成用户拖动。 */
function moveMapProgrammatically(action: () => void) {
  originState.beginProgrammaticMove()
  try {
    action()
  } finally {
    window.setTimeout(() => originState.endProgrammaticMove(), 350)
  }
}

async function initMap() {
  const key = import.meta.env.VITE_AMAP_WEB_KEY
  const securityCode = import.meta.env.VITE_AMAP_SECURITY_CODE
  if (!key || !securityCode) {
    mapError.value = '尚未配置高德地图 Key / 安全密钥，请填写 frontend/.env.local 后重新构建。'
    return
  }
  try {
    window._AMapSecurityConfig = { securityJsCode: securityCode }
    AMapRef = await AMapLoader.load({ key, version: '2.0', plugins: ['AMap.Walking', 'AMap.Scale', 'AMap.ToolBar'] })
    if (!mapElement.value) return
    mapInstance = new AMapRef.Map(mapElement.value, { zoom: 10, center: [113.2644, 23.1291], viewMode: '2D' })
    mapInstance.addControl(new AMapRef.Scale())
    mapInstance.addControl(new AMapRef.ToolBar({ position: 'RB' }))
    await ensureWalking()
    if (import.meta.env.DEV) {
      (window as unknown as Record<string, unknown>).__metro2Map = mapInstance
    }
    mapInstance.on('dragend', onMapMovedByUser)
    mapInstance.on('zoomend', onMapMovedByUser)
    mapInstance.on('moveend', onMapMovedByUser)
    mapReady.value = true
    renderLine()
    if (props.selectedStationId !== null) await loadNearby(props.selectedStationId)
  } catch (error) {
    mapError.value = error instanceof Error ? error.message : '高德地图加载失败'
  }
}

function onMapMovedByUser() {
  if (!mapInstance || originState.isProgrammaticMove()) return
  const center = mapInstance.getCenter()
  originState.setMapCenter({ longitude: Number(center.getLng()), latitude: Number(center.getLat()) }, { manual: true })
  scheduleRecenter()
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
  lineOverlay = new AMapRef.Polyline({ path, strokeColor: '#1f6fb2', strokeWeight: 6, strokeOpacity: 0.85, showArrow: true, lineJoin: 'round', bubble: true })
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
    marker.on('click', () => {
      originState.cancelManualInteraction()
      emit('select-station', station.id)
    })
    mapInstance.add(marker)
    mapInstance.add(label)
    stationOverlays.push(marker, label)
  })
  focusStation()
}

/** 把地图中心固定到所选站点。 */
function focusStation(zoom = 15) {
  const anchor = originState.searchCenter()
  if (!mapInstance || !anchor) return
  moveMapProgrammatically(() => mapInstance.setZoomAndCenter(zoom, [anchor.longitude, anchor.latitude]))
}

function clearRecenterTimer() {
  if (recenterTimer !== null) {
    window.clearTimeout(recenterTimer)
    recenterTimer = null
  }
}

/** 手动移动后 3 秒检查一次：中心仍不在站点容差内就自动回位。计时可被取消。 */
function scheduleRecenter() {
  if (!centerLocked.value) return
  clearRecenterTimer()
  recenterTimer = window.setTimeout(() => {
    recenterTimer = null
    if (!originState.shouldRecenter(Date.now())) return
    centerHint.value = '地图已自动回到所选站点中心（' + RECENTER_DELAY_MS / 1000 + ' 秒规则，容差 ' + RECENTER_TOLERANCE_METERS + ' 米）。'
    focusStation(mapInstance ? mapInstance.getZoom() : 15)
  }, RECENTER_DELAY_MS)
}

/**
 * 站点锚点绑定。当前 24 站坐标来自高德 POI、尚未实地核实，也没有核实过的地理围栏，
 * 因此一律按站点固定坐标作为导航起点与检索圆心，不用 GPS 判断用户在不在站内。
 */
function bindSelectedStation() {
  const station = props.stations.find((item) => item.id === props.selectedStationId)
  const point = station ? coordinates(station) : null
  if (!station || !point) {
    originState.setStation(null)
    return
  }
  originState.setStation({
    stationId: station.id,
    stationName: station.stationName,
    longitude: point[0],
    latitude: point[1],
    verified: false,
    geofenceRadiusMeters: null,
    entrance: null,
  })
}

function clearRecenterHint() {
  centerHint.value = ''
}

const centerLocked = ref(true)
const centerHint = ref('')

/** 只采集手机真实位置，不参与导航起点与 500 米判定。 */
async function captureDevice() {
  const anchor = originState.searchCenter()
  if (!anchor) {
    positionNote.value = '未选择站点，暂不请求定位。'
    return
  }
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    positionNote.value = '该浏览器不支持定位，距离一律按地铁站计算。'
    originState.setDeviceLocation(null)
    return
  }
  await new Promise<void>((resolve) => {
    let settled = false
    const done = (note: string, fix: { longitude: number; latitude: number; accuracyMeters: number } | null) => {
      if (settled) return
      settled = true
      if (fix) {
        originState.setDeviceLocation({
          longitude: fix.longitude,
          latitude: fix.latitude,
          accuracyMeters: fix.accuracyMeters ?? null,
          capturedAt: Date.now(),
          coordinateSystem: 'GCJ02',
        })
        deviceFix.value = { at: Date.now(), accuracyMeters: fix?.accuracyMeters ?? null }
        renderDeviceMarker(fix)
      } else {
        originState.setDeviceLocation(null)
        deviceFix.value = null
      }
      positionNote.value = note
      resolve()
    }
    const timer = window.setTimeout(() => done("定位超时，距离按地铁站计算。", null), 8000)
    navigator.geolocation.getCurrentPosition(
      (coords) => {
        window.clearTimeout(timer)
        const converted = wgs84ToGcj02(coords.coords.longitude, coords.coords.latitude)
        done('已取得手机定位，误差约 ' + Math.round(coords.coords.accuracy || 0) + ' 米。', {
          longitude: converted[0], latitude: converted[1], accuracyMeters: coords.coords.accuracy || 0,
        })
      },
      (error) => {
        window.clearTimeout(timer)
        const reason = error.code === 1 ? '定位权限被拒绝' : '定位失败（地下或无 GPS 信号时常见）'
        done(reason + '，距离一律按地铁站计算，不影响厕所查询。', null)
      },
      { enableHighAccuracy: true, timeout: 8000, maximumAge: 60000 },
    )
    const wgs = anchor
    void wgs
  })
}

function renderDeviceMarker(fix: { longitude: number; latitude: number } | null) {
  if (!mapInstance || !AMapRef) return
  if (deviceMarker) { mapInstance.remove(deviceMarker); deviceMarker = null }
  if (!fix) return
  deviceMarker = new AMapRef.Circle({ center: [fix.longitude, fix.latitude], radius: 60, strokeColor: '#c2410c', strokeWeight: 1.5, fillColor: '#c2410c', fillOpacity: 0.15 })
  mapInstance.add(deviceMarker)
}

async function loadNearby(stationId: number) {
  if (!mapInstance || !AMapRef) return
  bindSelectedStation()
  if (lastLoadedStation === stationId && nearby.value) {
    focusStation()
    return
  }
  nearbyLoading.value = true
  nearbyError.value = ''
  resetRoute()
  clearRecenterHint()
  try {
    nearby.value = await getNearbyToilets(stationId)
    lastLoadedStation = stationId
    await resolveOutside()
    await captureDevice()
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
  const center = originState.searchCenter()
  if (!center) return
  const pair = [center.longitude, center.latitude] as [number, number]
  const radius = Math.min(Number(data.radiusMeters) || SEARCH_RADIUS_METERS, SEARCH_RADIUS_METERS)
  if (data.outsideSource === 'AMAP_WEB_SERVICE' && data.outsideAmapPois.length) {
    outsideList.value = data.outsideAmapPois
      .filter((poi) => withinRadius(center, Number(poi.longitude), Number(poi.latitude), radius))
      .map((poi) => ({
        amapId: poi.amapId,
        name: poi.name,
        address: poi.address,
        longitude: Number(poi.longitude),
        latitude: Number(poi.latitude),
        distanceMeters: Number(poi.straightLineMeters ?? poi.distanceMeters ?? 0),
        typeCode: poi.typeCode,
        typeName: poi.typeName,
        poiKind: poi.poiKind,
        media: poi.media as unknown[],
      } as unknown as BrowserPoi & { media?: unknown }))
    outsideSource.value = '后端高德 Web服务'
    return
  }
  try {
    outsideList.value = await searchNearbyToilets(pair, radius)
    outsideSource.value = '前端高德 JS API'
  } catch (error) {
    outsideList.value = []
    outsideSource.value = error instanceof Error ? '检索失败：' + error.message : '检索失败'
  }
}

/** 前端二次过滤：站点直线距离超过 500 米的一律不作为站外结果。 */
function withinRadius(center: { longitude: number; latitude: number }, longitude: number, latitude: number, radius: number) {
  if (!Number.isFinite(longitude) || !Number.isFinite(latitude)) return false
  const meters = Math.round(haversineMeters(center, { longitude, latitude }))
  return meters !== null && meters <= radius
}

function renderNearby() {
  if (!mapInstance || !AMapRef || !nearby.value) return
  toiletMarkers = removeOverlays(toiletMarkers)
  if (radiusCircle) { mapInstance.remove(radiusCircle); radiusCircle = null }
  const center = originState.searchCenter()
  if (!center) return
  radiusCircle = new AMapRef.Circle({
    center: [center.longitude, center.latitude],
    radius: SEARCH_RADIUS_METERS,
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
      content: '<div class="toilet-pin ' + (inStation ? 'in' : 'out') + (expandedKey.value === item.key ? ' active' : '') + '">' + (item.stationMeters === null ? '站' : item.stationMeters + 'm') + '</div>',
    })
    marker.on('click', () => {
      originState.cancelManualInteraction()
      toggleEntry(item)
    })
    mapInstance.add(marker)
    toiletMarkers.push(marker)
  })
  focusStation()
}

const genderTabs = GENDER_TABS

const activeTab = ref<GenderTab>('ALL')

/** 合并后车站选择直接放进地图工作台，不再依赖另一个视图。 */
const stationQuery = ref('')
const filteredStations = computed(() => {
  const q = stationQuery.value.trim().toLowerCase()
  if (!q) return props.stations
  return props.stations.filter((item) => {
    const name = String(item.stationName || '').toLowerCase()
    const code = String(item.stationCode || '').toLowerCase()
    const digits = (item.stationCode || "").replace(/\D+/g, "")
    return name.includes(q) || code.includes(q) || digits.includes(q.replace(/^0+/, '')) || String(item.stationOrder) === q
  })
})

/** 展开条目时按需拉取设施详情，用于楼层、付费区与站内分步路线。 */
const detail = ref<FacilityDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref('')

function facilityIdOf(key: string): number | null {
  if (!key.startsWith('FACILITY:')) return null
  const id = Number(key.split(':')[1])
  return Number.isFinite(id) ? id : null
}

async function loadDetail(key: string) {
  const id = facilityIdOf(key)
  detail.value = null
  detailError.value = ''
  if (id === null) return
  detailLoading.value = true
  try {
    detail.value = await getFacilityDetail(id)
  } catch (error) {
    detailError.value = error instanceof Error ? error.message : '该设施的完整资料暂不可用。'
  } finally {
    detailLoading.value = false
  }
}

/** 全部标签下按分类分组；选中具体分类时保持单列，避免二次嵌套。 */
const grouped = computed(() => {
  if (activeTab.value !== 'ALL') return []
  return groupByCategory(filteredEntries.value).map((group) => ({ ...group, items: sortGroupItems(group.items) }))
})
const showGroups = computed(() => activeTab.value === 'ALL' && grouped.value.length > 0)
/** 分组视图与单列视图共用一套渲染：选中具体分类时视为一个分组。 */
const renderGroups = computed(() => {
  if (showGroups.value) return grouped.value
  const tab = genderTabs.find((item) => item.key === activeTab.value) || genderTabs[0]
  return [{
    key: tab.key,
    label: tab.label,
    icon: 'toilet',
    confirmed: filteredEntries.value.some((item) => item.tagsConfirmed),
    items: sortGroupItems(filteredEntries.value),
  }]
})

/** 标签一律来自后端：库内明确字段或后台人工录入。这里不再从名称猜性别，也不再有 UNISEX 兜底。 */
function matchesTab(item: ToiletEntry, tab: GenderTab) {
  return matchesTagTab(item, tab)
}

const filteredEntries = computed(() => entries.value.filter((item) => matchesTab(item, activeTab.value)))

/** 超出 500 米被剔除的候选总数，用于说明业务边界确实生效。 */
const excludedTotal = computed(() => {
  const data = nearby.value as any
  const counts = data?.counts || {}
  return (counts.outsideExcludedBeyondRadius || 0) + (data?.facilityExcludedBeyondRadius || 0)
})

/** 待核实点位的数量，用于向乘客说明筛选结果为空不等于没有厕所。 */
const tabUnlabelledCount = computed(() => entries.value.filter((item) => !item.tagsConfirmed).length)

function tabCount(tab: GenderTab) {
  return entries.value.filter((item) => matchesTab(item, tab)).length
}

function selectTab(tab: GenderTab) {
  activeTab.value = tab
  renderNearby()
}

function buildEntries() {
  const data = nearby.value
  if (!data) {
    entries.value = []
    return
  }
  const list: ToiletEntry[] = []
  const pushFacility = (item: any, origin: string, verified: boolean) => {
    const longitude = item.longitude === null || item.longitude === undefined ? null : Number(item.longitude)
    const latitude = item.latitude === null || item.latitude === undefined ? null : Number(item.latitude)
    list.push({
      key: 'FACILITY:' + item.facility_id,
      name: item.facility_name,
      address: item.location_desc || item.target_name || '',
      scope: verified ? (item.locationScope || 'UNKNOWN') : 'UNKNOWN',
      scopeLabel: verified ? (item.scopeLabel || '待确认') : '待核实',
      scopeBasis: verified ? (item.scopeBasis || '库内标注') : '资料未经实地核实',
      longitude,
      latitude,
      stationMeters: originState.distanceFromStation(longitude === null || latitude === null ? null : { longitude, latitude }),
      userMeters: originState.userDistance(longitude === null || latitude === null ? null : { longitude, latitude }),
      tags: ((item.tags || []) as string[]),
      tagsConfirmed: item.tagsConfirmed === true,
      navEligibility: String(item.navEligibility || 'NOT_NAVIGABLE'),
      origin,
      media: (item.media || []) as ToiletEntry['media'],
    })
  }
  ;(data.inStationFacilities || []).forEach((item) => pushFacility(item, '已核实设施', true))
  ;(data.verifiedOutsideFacilities || []).forEach((item) => pushFacility(item, '已核实设施', true))
  ;(data.unknownScopeFacilities || []).forEach((item) => pushFacility(item, '已核实设施', true))
  ;(data.pendingFacilities || []).forEach((item) => pushFacility(item, '待核实资料', false))
  ;(data.historicalCandidates || []).forEach((item: any) => {
    list.push({
      key: 'CANDIDATE:' + item.candidate_code,
      name: item.candidate_name,
      address: item.location_desc,
      scope: item.locationScope || 'UNKNOWN',
      scopeLabel: item.scopeLabel || '待确认',
      scopeBasis: item.scopeBasis || '历史资料，未实地核实',
      longitude: null,
      latitude: null,
      stationMeters: null,
      userMeters: null,
      tags: [],
      tagsConfirmed: false,
      navEligibility: 'NOT_NAVIGABLE',
      origin: '历史资料 2025-01',
      media: (item.media || []) as ToiletEntry['media'],
    })
  })
  outsideList.value.forEach((poi) => {
    const meters = originState.distanceFromStation({ longitude: poi.longitude, latitude: poi.latitude })
    if (meters === null || meters > SEARCH_RADIUS_METERS) return
    list.push({
      key: 'AMAP:' + poi.amapId,
      name: poi.name,
      address: poi.address,
      scope: poi.locationScope || 'OUTSIDE_STATION',
      scopeLabel: poi.scopeLabel || '站外',
      scopeBasis: '高德兴趣点位置，未实地核实',
      longitude: poi.longitude,
      latitude: poi.latitude,
      stationMeters: meters,
      userMeters: originState.userDistance({ longitude: poi.longitude, latitude: poi.latitude }),
      tags: [],
      tagsConfirmed: false,
      navEligibility: poiNavEligibility(poi),
      origin: outsideSource.value || '高德参考',
      media: ((poi as unknown as { media?: ToiletEntry['media'] }).media) || [],
    })
  })
  const rank = (scope: string) => (scope === 'IN_STATION' ? 0 : scope === 'SUSPECTED_IN_STATION' ? 1 : scope === 'OUTSIDE_STATION' ? 2 : 3)
  list.sort((left, right) => {
    if (rank(left.scope) !== rank(right.scope)) return rank(left.scope) - rank(right.scope)
    const dl = left.stationMeters === null ? Number.MAX_SAFE_INTEGER : left.stationMeters
    const dr = right.stationMeters === null ? Number.MAX_SAFE_INTEGER : right.stationMeters
    return dl - dr
  })
  entries.value = list
}

/** 前端备用检索没有后端分级结果，按高德类目码补一套同样的判定。 */
function poiNavEligibility(poi: BrowserPoi): string {
  if (poi.navEligibility) return poi.navEligibility
  if (poi.poiKind === 'PUBLIC_TOILET') return POI_REFERENCE_ONLY
  if (poi.poiKind === 'BUILDING_TOILET') return BUILDING_CANDIDATE
  return NOT_NAVIGABLE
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
    detail.value = null
    detailError.value = ''
    return
  }
  expandedKey.value = item.key
  guidanceText.value = ''
  guidanceBy.value = ''
  manualGuide.value = ''
  void loadDetail(item.key)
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
      distanceMeters: item.stationMeters,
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

/** 网页步行路线与高德 APP 唤起共用同一个起点，避免两条路线不是一条路。 */
function navOrigin() {
  const origin = originState.navigationOrigin()
  if (!origin) return null
  return { longitude: origin.point.longitude, latitude: origin.point.latitude, name: origin.label }
}

/**
 * 车站本身的坐标。厕所点位未经核实时仍然可以先把人导航到车站，
 * 进站后按站内导向标识或照片路线找厕所——这比完全没有导航入口有用。
 */
function stationTarget() {
  const anchor = originState.searchCenter()
  const st = nearby.value?.station
  if (!anchor || !st) return null
  return { longitude: anchor.longitude, latitude: anchor.latitude, name: st.station_name + ' 地铁站' }
}

function openStationNav(kind: 'app' | 'web') {
  const dest = stationTarget()
  const origin = navOrigin()
  if (!dest || !origin) {
    navHintText.value = '还没有可用的车站坐标或起点，无法发起导航。'
    return
  }
  if (kind === 'app') {
    window.location.href = amapNavigationUrl(dest, origin, 'walk', true)
    navHintText.value = '已按' + origin.name + '到' + dest.name + '发起步行导航。进站后请按站内导向标识寻找厕所。'
  } else {
    window.open(amapH5RouteUrl(dest, origin), '_blank', 'noopener')
  }
}

function targetOf(item: ToiletEntry) {
  if (item.longitude === null || item.latitude === null) return null
  return { longitude: item.longitude, latitude: item.latitude, name: item.name }
}

function openEntryInAmapApp(item: ToiletEntry) {
  const target = targetOf(item)
  if (!target) return
  if (!canNavigate(item)) {
    navHintText.value = '该点位没有可靠的导航资格，不能直接导航。'
    return
  }
  const origin = navOrigin()
  if (!origin) {
    navHintText.value = '还没有选定站点，无法确定导航起点。'
    return
  }
  window.location.href = amapNavigationUrl(target, origin, 'walk', true)
  navHintText.value = '已按' + origin.name + '到' + item.name + '发起导航。若没有唤起高德 APP，请用下面的网页步行导航。'
}

function openEntryInAmapWeb(item: ToiletEntry) {
  const target = targetOf(item)
  if (!target) return
  window.open(amapH5RouteUrl(target, navOrigin()), '_blank', 'noopener')
}

function resetRoute() {
  manualGuide.value = ''
  routeSteps.value = []
  routeSummary.value = ''
  routeTarget.value = ''
  routeError.value = ''
  if (walking) walking.clear()
}

/** 高德步行路线。起点固定取 navigationOrigin()，与高德 APP 唤起使用同一套坐标。 */
async function planRoute(target: [number, number], label: string) {
  routeError.value = ''
  routeTarget.value = label
  routeSummary.value = '正在规划步行路线……'
  const ready = await ensureWalking()
  if (!ready) {
    routeSummary.value = ''
    routeError.value = '步行路线插件不可用，请刷新页面重试，或改用高德APP导航。'
    return
  }
  const origin = originState.navigationOrigin()
  if (!origin) {
    routeSummary.value = ''
    routeError.value = '还没有选定站点，无法确定导航起点。'
    return
  }
  const start = [origin.point.longitude, origin.point.latitude] as [number, number]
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
      ? '从' + origin.label + '出发，全程约 ' + (total >= 1000 ? (total / 1000).toFixed(1) + ' 公里' : Math.round(total) + ' 米')
        + (seconds ? '，步行约 ' + Math.max(1, Math.round(seconds / 60)) + ' 分钟' : '')
      : '路线已生成'
  })
}

function toggleCenterLock() {
  centerLocked.value = !centerLocked.value
  if (!centerLocked.value) {
    clearRecenterTimer()
    centerHint.value = '已暂停中心锁定，地图可自由拖动。导航起点仍按地铁站计算。'
  } else {
    clearRecenterHint()
    scheduleRecenter()
  }
}

watch(() => props.stations, () => renderLine(), { deep: true })
watch(() => props.selectedStationId, async (id) => {
  if (id === null || !mapInstance || !AMapRef) return
  clearRecenterTimer()
  bindSelectedStation()
  focusStation()
  renderLine()
  await loadNearby(id)
});

onMounted(initMap)
onBeforeUnmount(() => {
  clearRecenterTimer()
  if (mapInstance) mapInstance.destroy()
  mapInstance = null
})
</script>

<template>
  <section class="workbench">
    <header class="wb-bar">
      <div class="wb-bar-left">
        <span class="line-chip">2 号线</span>
        <h2 class="wb-title">{{ nearby ? nearby.station.station_name : '选择车站' }}</h2>
        <span v-if="nearby" class="wb-order">第 {{ String(nearby.station.station_order).padStart(3, '0') }} 站</span>
      </div>
      <div class="wb-stats">
        <div class="wb-stat"><span class="u-caps">半径</span><b class="num">{{ nearby ? nearby.radiusMeters : 500 }}<small>m</small></b></div>
        <div class="wb-stat"><span class="u-caps">点位</span><b class="num">{{ entries.length }}</b></div>
        <div class="wb-stat"><span class="u-caps">当前分类</span><b class="num">{{ filteredEntries.length }}</b></div>
        <div class="wb-stat"><span class="u-caps">超范围剔除</span><b class="num">{{ excludedTotal }}</b></div>
      </div>
    </header>

    <div class="wb-3col">
      <aside class="panel station-rail">
        <div class="panel-head">
          <div><h2>车站</h2><p>{{ filteredStations.length }} / {{ stations.length }}</p></div>
        </div>
        <div class="panel-pad">
          <span class="input-affix">
            <AppIcon name="search" :size="14" />
            <input v-model="stationQuery" class="search-input" type="search" placeholder="站名 / 编号" aria-label="搜索车站" />
          </span>
        </div>
        <div class="station-scroll">
          <p v-if="!filteredStations.length" class="fine-print" style="padding: var(--s-3)">没有匹配的车站。</p>
          <button
            v-for="item in filteredStations"
            :key="item.id"
            class="station-item"
            :class="{ active: item.id === selectedStationId }"
            @click="emit('select-station', item.id)"
          >
            <span class="station-order">{{ String(item.stationOrder).padStart(2, '0') }}</span>
            <span class="station-name u-truncate">{{ item.stationName }}</span>
            <span v-if="!item.longitude" class="chip">无坐标</span>
          </button>
        </div>
      </aside>

      <div class="panel map-col">
        <div class="map-shell">
          <div ref="mapElement" class="map-canvas" />
          <div v-if="mapError" class="map-placeholder">
            <AppIcon name="alert" :size="24" /><strong>地图未就绪</strong><span>{{ mapError }}</span>
          </div>
          <div v-else-if="!mapReady" class="map-placeholder"><span>正在加载高德地图……</span></div>
          <div class="map-legend">
            <span><i class="lg-dot lg-station"></i>车站</span>
            <span><i class="lg-dot lg-in"></i>站内</span>
            <span><i class="lg-dot lg-out"></i>站外</span>
            <span><i class="lg-ring"></i>500 米</span>
          </div>
          <div class="map-tools">
            <button class="icon-btn" :class="{ on: centerLocked }" @click="toggleCenterLock">
              <AppIcon name="target" :size="14" /><span>{{ centerLocked ? '锁定中' : '未锁定' }}</span>
            </button>
            <button class="icon-btn" title="移回所选站点" @click="focusStation()">
              <AppIcon name="compass" :size="14" />
            </button>
          </div>
        </div>
        <div class="map-caption">
          <AppIcon name="info" :size="13" />
          <span>导航起点固定为所选地铁站坐标（尚未实地核实）；站内厕所不以站点中心点作为导航目标。{{ centerHint }}</span>
        </div>
      </div>

      <div class="panel list-col">
        <div class="panel-head">
          <div><h2>厕所分类清单</h2><p>按类型分组，组内站内优先、距站点升序</p></div>
          <span class="badge badge-neutral">{{ filteredEntries.length }}</span>
        </div>

        <div v-if="nearbyLoading" class="card-body sk-list">
          <div v-for="n in 4" :key="n" class="sk sk-block" />
        </div>
        <div v-else-if="nearbyError" class="card-body">
          <div class="notice notice-danger"><AppIcon name="alert" :size="14" /><span>{{ nearbyError }}</span></div>
        </div>
        <template v-else-if="nearby">
          <div class="filter-strip">
            <div class="gender-tabs" role="tablist">
              <button
                v-for="tab in genderTabs"
                :key="tab.key"
                class="gender-tab"
                :class="{ active: activeTab === tab.key }"
                role="tab"
                :aria-selected="activeTab === tab.key"
                @click="selectTab(tab.key)"
              >{{ tab.label }}<span class="num">{{ tabCount(tab.key) }}</span></button>
            </div>
            <p v-if="positionNote" class="position-note"><AppIcon name="pin" :size="12" /> {{ positionNote }}</p>
          </div>

          <div v-if="!filteredEntries.length" class="empty-state">
            <AppIcon class="empty-icon" name="inbox" :size="28" />
            <strong>{{ entries.length ? '这个分类下没有点位' : '该站暂无厕所记录' }}</strong>
            <p>{{ entries.length ? '换一个分类看看，或改选相邻站点。' : '没有查到记录不等于该站没有厕所，请以车站现场导向标识为准。' }}</p>
            <p v-if="tabUnlabelledCount" class="fine-print">另有 {{ tabUnlabelledCount }} 个点位类型待核实，不参与分类筛选。</p>
          </div>

          <div v-else class="entry-list">
            <section v-for="group in renderGroups" :key="group.key" class="cat-group">
              <div class="cat-head">
                <AppIcon :name="group.icon" :size="14" />
                <h3>{{ group.label }}</h3>
                <span class="num cat-n">{{ group.items.length }}</span>
                <span v-if="!group.confirmed" class="chip">资料标注，未实地核实</span>
              </div>

              <article v-for="item in group.items" :key="group.key + item.key" class="entry" :class="{ expanded: expandedKey === item.key }">
                <button class="entry-head" @click="toggleEntry(item)">
                  <span class="scope-tag" :class="scopeClass(item.scope)">{{ item.scopeLabel }}</span>
                  <span class="entry-main">
                    <strong>{{ item.name }}</strong>
                    <small>{{ item.address || '位置待确认' }}</small>
                    <small v-if="tagLabels(item).length" class="entry-tags">{{ tagLabels(item).join(' · ') }}</small>
                  </span>
                  <span class="entry-dist">
                    <b v-if="item.stationMeters !== null" class="num">{{ item.stationMeters }}<small>m</small></b>
                    <b v-else class="num muted">—</b>
                    <small v-if="item.userMeters !== null" class="num">距你 {{ item.userMeters }}m</small>
                    <small v-else>距你未获取</small>
                  </span>
                </button>

                <div v-if="expandedKey === item.key" class="entry-body">
                  <p class="scope-basis">{{ item.scopeBasis }} · 来源 {{ item.origin }}</p>

                  <div v-if="detailLoading" class="sk-list">
                    <div class="sk sk-line w-60" /><div class="sk sk-line w-80" />
                  </div>
                  <div v-else-if="detailError" class="notice notice-info">
                    <AppIcon name="info" :size="13" /><span>{{ detailError }}</span>
                  </div>
                  <template v-else-if="detail">
                    <div class="detail-grid">
                      <div><span>所在楼层</span><strong>{{ detail.floorDesc || '未核实' }}</strong></div>
                      <div><span>是否站内</span><strong>{{ triStateLabel(detail.inStation, { YES: '站内', NO: '站外' }) }}</strong></div>
                      <div><span>付费区</span><strong>{{ paidAreaLabel(detail.paidAreaStatus) }}</strong></div>
                      <div><span>最近出口</span><strong>{{ detail.exitNo || '未核实' }}</strong></div>
                      <div><span>设施类型</span><strong>{{ facilityTypeLabel(detail.facilityType) }}</strong></div>
                      <div><span>开放状态</span><strong>{{ operatingLabel(detail.operatingStatus) }}</strong></div>
                      <div><span>母婴室位置</span><strong>{{ detail.motherBabyLocationDesc || triStateLabel(detail.hasMotherBaby) }}</strong></div>
                      <div><span>无障碍位置</span><strong>{{ detail.accessibleLocationDesc || triStateLabel(detail.hasAccessibleFacility) }}</strong></div>
                      <div><span>开放时间</span><strong>{{ detail.openTimeDesc || '未核实' }}</strong></div>
                      <div><span>最近核实</span><strong>{{ formatDateTime(detail.lastVerifiedAt) }}</strong></div>
                    </div>
                    <div v-if="detail.disclosure === 'UNVERIFIED_LEAD'" class="notice notice-warn">
                      <AppIcon name="alert" :size="13" />
                      <span>该条为历史资料线索，未完成实地核实，不提供精准导航。</span>
                    </div>
                    <RouteGuide :routes="detail.routes" @preview="previewPhoto = $event" />
<FeedbackForm
                      :station-id="detail.stationId"
                      :station-name="detail.stationName"
                      :facility-id="detail.id"
                      :facility-name="detail.facilityName"
                    />
                  </template>

                  <div v-if="routeTarget === item.name && routeSteps.length" class="route-steps">
                    <p class="route-total"><AppIcon name="walk" :size="13" /> {{ routeSummary }}</p>
                    <ol>
                      <li v-for="(step, index) in routeSteps" :key="index">
                        <span class="step-no">{{ index + 1 }}</span>
                        <span class="step-text">{{ step.instruction }}</span>
                        <span class="step-dist num">{{ step.distance >= 1000 ? (step.distance / 1000).toFixed(1) + ' km' : Math.round(step.distance) + ' m' }}</span>
                      </li>
                    </ol>
                  </div>
                  <div v-else-if="routeError && routeTarget === item.name" class="notice notice-warn">
                    <AppIcon name="alert" :size="13" /><span>{{ routeError }}</span>
                  </div>
                  <div v-else-if="manualGuide && routeTarget === item.name" class="manual-guide">
                    <strong>站内指引</strong><p>{{ manualGuide }}</p>
                    <small>来自历史公开资料，暂无精准坐标；请按描述到站内核对。</small>
                  </div>

                  <div v-if="item.media.length" class="media-strip">
                    <figure v-for="shot in item.media" :key="shot.assetId">
                      <img :src="shot.url" :alt="shot.caption || item.name" />
                      <figcaption v-if="shot.caption">{{ shot.caption }}</figcaption>
                    </figure>
                  </div>

                  <div class="entry-actions">
                    <button class="primary-button btn-sm" :disabled="guidanceBusy" @click.stop="askGuidance(item)">
                      <AppIcon name="gauge" :size="13" /> {{ guidanceBusy ? '生成中…' : '路线指引' }}
                    </button>
                    <button v-if="canNavigate(item) && item.longitude !== null" class="secondary-button btn-sm" @click.stop="openEntryInAmapApp(item)">
                      <AppIcon name="phone" :size="13" /> {{ precisionNavAllowed(item) ? '高德APP' : '导航到标注点' }}
                    </button>
                    <button v-if="canNavigate(item) && item.longitude !== null" class="ghost-button btn-sm" @click.stop="openEntryInAmapWeb(item)">
                      <AppIcon name="walk" :size="13" /> 网页步行
                    </button>
                    <button v-else class="ghost-button btn-sm" @click.stop="openStationNav('app')">
                      <AppIcon name="pin" :size="13" /> 先导航到本站
                    </button>
                    <button class="ghost-button btn-sm" @click.stop="openStationNav('web')">
                      <AppIcon name="walk" :size="13" /> 到本站步行
                    </button>
                  </div>
                  <p class="nav-note">{{ eligibilityLabel(item) }} · {{ navHint(item) }}</p>
                  <p v-if="navHintText" class="nav-note">{{ navHintText }}</p>

                  <div v-if="guidanceText" class="guidance-box">
                    <p>{{ guidanceText }}</p><small>来源：{{ guidanceBy }} · 以现场标识为准</small>
                  </div>
                </div>
              </article>
            </section>
          </div>
        </template>
        <div v-else class="empty-state">
          <AppIcon class="empty-icon" name="list" :size="28" />
          <strong>先在左侧选择车站</strong>
          <span>选定后自动按 500 米给出站内与站外点位。</span>
        </div>
      </div>
    </div>

    <div v-if="previewPhoto" class="photo-mask" @click="previewPhoto = ''">
      <img :src="previewPhoto" alt="现场照片大图" />
      <span>点击任意位置关闭</span>
    </div>
  </section>
</template>
