<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AMapLoader from '@amap/amap-jsapi-loader'
import type { Facility } from '../types'
declare global { interface Window { _AMapSecurityConfig?: { securityJsCode: string } } }
const props = defineProps<{ facilities: Facility[] }>()
const mapElement = ref<HTMLDivElement | null>(null)
const mapError = ref('')
const mapReady = ref(false)
const markerCount = ref(0)
let mapInstance: any = null
let AMapRef: any = null
let markers: any[] = []

async function renderMarkers() {
  if (!mapInstance || !AMapRef) return
  markers.forEach((marker) => mapInstance.remove(marker)); markers = []
  const available = props.facilities.filter((item) => item.hasVerifiedNavigationTarget && item.targetLongitude !== null && item.targetLatitude !== null)
  for (const item of available) {
    const marker = new AMapRef.Marker({
      position: [item.targetLongitude, item.targetLatitude],
      title: item.facilityName,
    })
    marker.on('click', () => {
      const info = new AMapRef.InfoWindow({
        content: `<div style="padding:8px;max-width:220px"><strong>${escapeHtml(item.facilityName)}</strong><p>${escapeHtml(item.locationDesc ?? '已核实导航目标')}</p></div>`,
      })
      info.open(mapInstance, marker.getPosition())
    })
    markers.push(marker)
  }
  if (markers.length) mapInstance.add(markers)
  markerCount.value = markers.length
  // 地图视角缩放到标记范围
  if (markers.length) {
    mapInstance.setFitView(markers, false, [40, 40, 40, 40])
  }
}
function escapeHtml(value: string) {
  return value.replace(/[&<>"']/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char] ?? char)
}
onMounted(async () => {
  const key = import.meta.env.VITE_AMAP_WEB_KEY
  const securityCode = import.meta.env.VITE_AMAP_SECURITY_CODE
  if (!key || !securityCode) { mapError.value = '尚未配置高德地图 Key / 安全密钥。请先配置 frontend/.env.local。'; return }
  try {
    window._AMapSecurityConfig = { securityJsCode: securityCode }
    AMapRef = await AMapLoader.load({ key, version: '2.0' })
    if (!mapElement.value) return
    mapInstance = new AMapRef.Map(mapElement.value, { zoom: 13, center: [113.2644, 23.1291], viewMode: '2D' })
    mapReady.value = true
    await renderMarkers()
  } catch (error) { mapError.value = error instanceof Error ? error.message : '高德地图加载失败' }
})
watch(() => props.facilities, renderMarkers, { deep: true })
onBeforeUnmount(() => { if (mapInstance) mapInstance.destroy() })
</script>
<template>
  <section class="map-shell">
    <div ref="mapElement" class="map-canvas" />
    <div v-if="mapError" class="map-placeholder"><strong>地图尚未就绪</strong><span>{{ mapError }}</span></div>
    <div v-else-if="!mapReady" class="map-placeholder">正在加载地图……</div>
    <p class="map-footnote">已显示 {{ markerCount }} 个标记（当前站点已核实导航目标）。</p>
  </section>
</template>
