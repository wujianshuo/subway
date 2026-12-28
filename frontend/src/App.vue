<script setup lang="ts">
import { onMounted, ref } from 'vue'
import LineMapPanel from './components/LineMapPanel.vue'
import AdminConsole from './components/AdminConsole.vue'
import QRCode from 'qrcode'
import { getAccessAddresses, getStations, errorMessage, type AccessAddress } from './services/api'
import type { Station } from './types'

/**
 * 应用外壳。
 *
 * 合并后只剩两个视图：站点查询（含地图、分类清单、站内指引、反馈）与管理后台。
 * 原来的"乘客查询"视图数据源与地图视图重复且恒为空，已并入 LineMapPanel。
 */
const activeView = ref<'line-map' | 'admin'>('line-map')
const stations = ref<Station[]>([])
const selectedStationId = ref<number | null>(null)
const loading = ref(false)
const error = ref('')
const accessAddresses = ref<AccessAddress[]>([])
const qrData = ref('')
const accessPort = window.location.port || '5173'
const appVersion = 'V0.5.1'


const DENSITY_KEY = 'metro2-density'
const densities: { key: 'cozy' | 'compact'; label: string; hint: string }[] = [
  { key: 'cozy', label: '常规', hint: '默认密度' },
  { key: 'compact', label: '紧凑', hint: '更接近后台表格的行高密度' },
]
const density = ref<'cozy' | 'compact'>('cozy')

/** 密度挂在 html[data-density] 上，由令牌层覆盖间距与控件高度，并记住选择。 */
function setDensity(mode: 'cozy' | 'compact') {
  density.value = mode
  document.documentElement.setAttribute('data-density', mode)
  try { localStorage.setItem(DENSITY_KEY, mode) } catch { /* 隐私模式下忽略 */ }
}

function restoreDensity() {
  let saved: string | null = null
  try { saved = localStorage.getItem(DENSITY_KEY) } catch { saved = null }
  setDensity(saved === 'compact' ? 'compact' : 'cozy')
}

const navTabs: { key: 'line-map' | 'admin'; label: string }[] = [
  { key: 'line-map', label: '站点查询' },
  { key: 'admin', label: '管理后台' },
]

async function loadStations() {
  loading.value = true
  error.value = ''
  try {
    const list = await getStations()
    stations.value = list
    // 默认选中第 1 站，避免地图首次加载时没有检索目标
    if (list.length && selectedStationId.value === null) {
      selectedStationId.value = list[0].id
    }
  } catch (cause) {
    error.value = errorMessage(cause, '无法连接后端服务。请确认数据库与后端已启动。')
  } finally {
    loading.value = false
  }
}

async function loadAccess() {
  try {
    const list = await getAccessAddresses()
    accessAddresses.value = list
    const primary = list.find((item) => !item.hotspot) || list[0]
    if (primary) {
      qrData.value = await QRCode.toDataURL('http://' + primary.ip + ':' + accessPort + '/', { width: 116, margin: 1 })
    }
  } catch {
    // 取不到局域网地址时不显示二维码，不影响查询
  }
}

onMounted(() => { restoreDensity(); loadStations(); loadAccess() })
</script>

<template>
  <div class="app-page">
    <header class="appbar">
      <a class="brand" href="/" @click.prevent="activeView = 'line-map'">
        <span class="brand-mark">M2</span>
        <span class="brand-text">
          <b>广州地铁 2 号线 · 厕所查询</b>
          <span>Guangzhou Metro Line 2 · Restroom Finder</span>
        </span>
      </a>

      <nav class="appbar-nav" aria-label="主导航">
        <div class="segmented" role="tablist">
          <button
            v-for="tab in navTabs"
            :key="tab.key"
            role="tab"
            :aria-selected="activeView === tab.key"
            :class="{ active: activeView === tab.key }"
            @click="activeView = tab.key"
          >{{ tab.label }}</button>
        </div>
      </nav>

      <div class="appbar-tools">
        <div class="segmented" role="group" aria-label="界面密度">
          <button
            v-for="d in densities"
            :key="d.key"
            :class="{ active: density === d.key }"
            :title="d.hint"
            @click="setDensity(d.key)"
          >{{ d.label }}</button>
        </div>
        <div class="appbar-status">
          <span class="dot" aria-hidden="true"></span>
          <span>{{ loading ? '正在载入车站' : stations.length + ' 站 / 仅输出已核实与待核实标注' }}</span>
        </div>
      </div>
    </header>

    <div class="shell">
      <p v-if="error && !stations.length" class="error-message">{{ error }}</p>

      <LineMapPanel
        v-if="activeView === 'line-map'"
        :stations="stations"
        :selected-station-id="selectedStationId"
        @select-station="selectedStationId = $event"
      />

      <AdminConsole v-else-if="activeView === 'admin'" />
    </div>

    <footer class="app-foot">
      <div class="app-foot-inner">
        <span>未核实信息一律标注待核实，不作为导航目标</span>
        <span v-if="qrData" class="foot-qr">
          <img :src="qrData" alt="手机扫码打开" class="foot-qr-img" />
          <span>
            <b>手机扫码打开</b>
            <code v-for="addr in accessAddresses" :key="addr.ip">
              {{ addr.hotspot ? '热点：' : '局域网：' }}http://{{ addr.ip }}:{{ accessPort }}/
            </code>
          </span>
        </span>
        <span>广州地铁 2 号线 · {{ appVersion }}</span>
      </div>
    </footer>
  </div>
</template>
