<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AMapLoader from '@amap/amap-jsapi-loader'
import { getStations, getStationFacilities } from '../services/api'
import type { Facility, Station } from '../types'
declare global { interface Window { _AMapSecurityConfig?: { securityJsCode: string } } }

const props = defineProps<{ facilities: Facility[]; selectedStation: Station | null }>()
const mapElement = ref<HTMLDivElement | null>(null)
const mapError = ref('')
const mapReady = ref(false)
const markerCount = ref(0)
let mapInstance: any = null
let AMapRef: any = null
let toiletMarkers: any[] = []
let stationMarkers: any[] = []
let linePolyline: any = null
let stationCoords: Map<number, [number, number]> = new Map()

function escapeHtml(value: string) {
  return value.replace(/[&<>"']/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char] ?? char)
}

async function loadStationCoords() {
  try {
    const stations = await getStations()
    for (const st of stations) {
      if (st.longitude !== null && st.latitude !== null) {
        stationCoords.set(st.id, [st.longitude, st.latitude])
      }
    }
  } catch { /* 站点坐标加载失败不阻断地图初始化 */ }
}

function clearToiletMarkers() {
  toiletMarkers.forEach((m) => mapInstance.remove(m))
  toiletMarkers = []
}

function clearStationLayer() {
  stationMarkers.forEach((m) => mapInstance.remove(m))
  stationMarkers = []
  if (linePolyline) {
    mapInstance.remove(linePolyline)
    linePolyline = null
  }
}

/** 画2号线全部24个站点标记 + 连线 */
function renderLineStations(stations: Station[], selectedId: number | null) {
  clearStationLayer()
  const valid = stations.filter((s) => s.longitude !== null && s.latitude !== null)
  if (!valid.length) return

  // 连线
  const path = valid.map((s) => new AMapRef.LngLat(s.longitude, s.latitude))
  linePolyline = new AMapRef.Polyline({
    path,
    strokeColor: '#2196F3',
    strokeWeight: 3,
    strokeOpacity: 0.6,
    zIndex: 10,
  })
  mapInstance.add(linePolyline)

  // 站点标记
  for (const st of valid) {
    const isSelected = st.id === selectedId
    const marker = new AMapRef.Marker({
      position: [st.longitude, st.latitude],
      title: st.stationName,
      content: `<div style="width:12px;height:12px;border-radius:50%;background:${isSelected ? '#FF5722' : '#2196F3'};border:2px solid #fff;box-shadow:0 1px 4px rgba(0,0,0,0.3);cursor:pointer"></div>`,
      offset: new AMapRef.Pixel(-6, -6),
      zIndex: isSelected ? 110 : 100,
    })
    marker.on('click', () => {
      const info = new AMapRef.InfoWindow({
        content: `<div style="padding:6px"><strong>${escapeHtml(st.stationName)}</strong><br/><span style="font-size:12px;color:#888">第${st.stationOrder}站 · ${isSelected ? '当前选中' : '点击左侧列表选择'}</span></div>`,
      })
      info.open(mapInstance, marker.getPosition())
    })
    stationMarkers.push(marker)
  }
  mapInstance.add(stationMarkers)

  // 视角缩放到选中站 + 附近厕所
  const selCoord = stationCoords.get(selectedId ?? -1)
  if (selCoord) {
    mapInstance.setCenter(selCoord)
    mapInstance.setZoom(15)
  }
}

/** 画选中站附近的厕所标记 */
async function renderToiletMarkers(stationId: number | null) {
  clearToiletMarkers()
  if (!stationId) { markerCount.value = 0; return }
  try {
    const facilities = await getStationFacilities(stationId)
    const available = facilities.filter((f) => f.hasVerifiedNavigationTarget && f.targetLongitude !== null && f.targetLatitude !== null)
    for (const item of available) {
      const marker = new AMapRef.Marker({
        position: [item.targetLongitude, item.targetLatitude],
        title: item.facilityName,
        content: `<div style="font-size:22px;cursor:pointer" title="${escapeHtml(item.facilityName)}">🚻</div>`,
        offset: new AMapRef.Pixel(-11, -11),
        zIndex: 120,
      })
      marker.on('click', () => {
        // 步行导航：从站点到厕所
        const selCoord = stationCoords.get(stationId)
        const navUrl = `https://uri.amap.com/navigation?from=${selCoord ? selCoord[0] + ',' + selCoord[1] : ''},${escapeHtml(props.selectedStation?.stationName ?? '')}&to=${item.targetLongitude},${item.targetLatitude},${escapeHtml(item.facilityName)}&mode=walk&policy=1&src=metro2_toilet&coordinate=gaode&callnative=1`
        window.open(navUrl, '_blank')
      })
      toiletMarkers.push(marker)
    }
    if (toiletMarkers.length) mapInstance.add(toiletMarkers)
    markerCount.value = toiletMarkers.length
  } catch { markerCount.value = 0 }
}

async function onStationChange(station: Station | null) {
  if (!mapInstance || !station) return
  await renderToiletMarkers(station.id)
  // 高亮选中站
  const allStations = await getStations()
  renderLineStations(allStations, station.id)
  // 自动触发步行导航提示
  const selCoord = stationCoords.get(station.id)
  if (selCoord) {
    mapInstance.setCenter(selCoord)
    mapInstance.setZoom(15)
  }
}

onMounted(async () => {
  const key = import.meta.env.VITE_AMAP_WEB_KEY
  const securityCode = import.meta.env.VITE_AMAP_SECURITY_CODE
  if (!key || !securityCode) { mapError.value = '尚未配置高德地图 Key / 安全密钥。请先配置 frontend/.env.local。'; return }
  try {
    window._AMapSecurityConfig = { securityJsCode: securityCode }
    AMapRef = await AMapLoader.load({ key, version: '2.0', plugins: ['AMap.Walking'] })
    if (!mapElement.value) return
    mapInstance = new AMapRef.Map(mapElement.value, { zoom: 12, center: [113.2700, 23.1500], viewMode: '2D' })
    mapReady.value = true
    await loadStationCoords()
    const allStations = await getStations()
    renderLineStations(allStations, props.selectedStation?.id ?? null)
    if (props.selectedStation) {
      await renderToiletMarkers(props.selectedStation.id)
      const coord = stationCoords.get(props.selectedStation.id)
      if (coord) { mapInstance.setCenter(coord); mapInstance.setZoom(15) }
    }
  } catch (error) { mapError.value = error instanceof Error ? error.message : '高德地图加载失败' }
})

watch(() => props.selectedStation, async (newStation) => {
  if (newStation && mapInstance) {
    await onStationChange(newStation)
  }
})

watch(() => props.facilities, async () => {
  if (props.selectedStation && mapInstance) {
    await renderToiletMarkers(props.selectedStation.id)
  }
})

onBeforeUnmount(() => { if (mapInstance) mapInstance.destroy() })
</script>
<template>
  <section class="map-shell">
    <div ref="mapElement" class="map-canvas" />
    <div v-if="mapError" class="map-placeholder"><strong>地图尚未就绪</strong><span>{{ mapError }}</span></div>
    <div v-else-if="!mapReady" class="map-placeholder">正在加载地图……</div>
    <p class="map-footnote">
      🔵 = 2号线站点 · 🟠 = 当前选中站 · 🚻 = 附近厕所 ·
      已显示 {{ markerCount }} 个厕所标记 · 点击 🚻 标记可发起从本站步行导航
    </p>
  </section>
</template>
