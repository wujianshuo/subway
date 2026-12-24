<script setup lang="ts">
import { onMounted, ref } from 'vue'
import QRCode from 'qrcode'
import LineMapPanel from './components/LineMapPanel.vue'
import AdminReviewPanel from './components/AdminReviewPanel.vue'
import { getAccessAddresses, getStations, type AccessAddress } from './services/api'
import type { Station } from './types'

const activeView = ref<'finder' | 'admin'>('finder')
const stations = ref<Station[]>([])
const selectedStationId = ref<number | null>(null)
const keyword = ref('')
const loading = ref(false)
const error = ref('')
const accessAddresses = ref<AccessAddress[]>([])
const qrData = ref('')
const accessPort = window.location.port || '5173'

async function loadStations() {
  loading.value = true
  error.value = ''
  try {
    stations.value = await getStations(keyword.value)
    if (stations.value.length && !stations.value.some((station) => station.id === selectedStationId.value)) {
      selectedStationId.value = stations.value[0].id
    }
  } catch {
    error.value = '连不上后端服务，请确认 MySQL 与 Spring Boot 已启动。'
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
      qrData.value = await QRCode.toDataURL('http://' + primary.ip + ':' + accessPort + '/', { width: 132, margin: 1 })
    }
  } catch {
    /* 拿不到局域网地址时不影响主流程 */
  }
}

onMounted(() => {
  loadStations()
  loadAccess()
})
</script>

<template>
  <main class="app-shell">
    <header class="masthead">
      <div class="brand">
        <span class="brand-badge">GZ<b>02</b></span>
        <div class="brand-text">
          <p class="brand-eyebrow">GUANGZHOU METRO · LINE 2</p>
          <h1 class="brand-title">地铁厕所查询</h1>
        </div>
      </div>
      <nav class="view-switch" aria-label="视图切换">
        <button :class="{ active: activeView === 'finder' }" @click="activeView = 'finder'">乘客查询</button>
        <button :class="{ active: activeView === 'admin' }" @click="activeView = 'admin'">数据后台</button>
      </nav>
    </header>

    <template v-if="activeView === 'finder'">
      <section class="picker">
        <div class="picker-head">
          <input v-model="keyword" class="picker-search" placeholder="搜索站点名称" @input="loadStations" />
          <span class="picker-count">{{ stations.length }} 站</span>
        </div>
        <p v-if="error" class="picker-error">{{ error }}</p>
        <div v-else-if="loading" class="picker-loading">正在加载站点……</div>
        <div v-else class="picker-rail">
          <button
            v-for="station in stations"
            :key="station.id"
            class="chip-station"
            :class="{ active: selectedStationId === station.id }"
            @click="selectedStationId = station.id"
          >
            <b>{{ String(station.stationOrder).padStart(2, '0') }}</b>
            <span>{{ station.stationName }}</span>
          </button>
        </div>
      </section>

      <section v-if="qrData" class="phone-access">
        <img :src="qrData" alt="手机扫码打开" class="phone-qr" />
        <div class="phone-access-text">
          <strong>手机扫码打开</strong>
          <p>手机与电脑连同一个 WiFi 后扫码即可；扫不开就试下面另一个地址。</p>
          <code v-for="addr in accessAddresses" :key="addr.ip">
            {{ addr.hotspot ? '移动热点：' : '局域网：' }}http://{{ addr.ip }}:{{ accessPort }}/
          </code>
        </div>
      </section>

      <LineMapPanel :stations="stations" :selected-station-id="selectedStationId" @select-station="selectedStationId = $event" />

      <footer class="app-foot">
        <span>站点坐标与周边兴趣点来自高德地图，尚未实地核实</span>
        <span class="dot">·</span>
        <span>未核实信息不作为导航承诺</span>
      </footer>
    </template>

    <AdminReviewPanel v-else />
  </main>
</template>