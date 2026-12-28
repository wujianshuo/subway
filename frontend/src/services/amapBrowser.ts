import AMapLoader from '@amap/amap-jsapi-loader'
import type { Station } from '../types'

declare global { interface Window { _AMapSecurityConfig?: { securityJsCode: string } } }

export interface ResolvedCoordinate {
  stationId: number
  stationName: string
  longitude: number
  latitude: number
  matchedName: string
  address: string
}

export interface CoordFailure { stationId: number; stationName: string; reason: string }

export interface BrowserPoi {
  amapId: string
  name: string
  address: string
  longitude: number
  latitude: number
  distanceMeters: number
  typeCode: string
  typeName: string
  poiKind: string
  navEligibility?: string
  locationScope?: string
  scopeLabel?: string
  straightLineMeters?: number
  media?: unknown[]
}

let amapLib: any = null
let loadTask: Promise<any> | null = null

/** 复用同一份高德 JS API 实例，避免重复注入脚本。 */
export async function ensureAMap(): Promise<any> {
  if (amapLib) return amapLib
  if (!loadTask) {
    const key = import.meta.env.VITE_AMAP_WEB_KEY
    const securityCode = import.meta.env.VITE_AMAP_SECURITY_CODE
    if (!key || !securityCode) {
      throw new Error('尚未配置高德 JS API Key，请检查 frontend/.env.local。')
    }
    window._AMapSecurityConfig = { securityJsCode: securityCode }
    loadTask = AMapLoader.load({
      key,
      version: '2.0',
      plugins: ['AMap.PlaceSearch', 'AMap.Geocoder'],
    }).then((lib) => { amapLib = lib; return lib }).catch((error) => { loadTask = null; throw error })
  }
  return loadTask
}

function sleep(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}

function withinGuangzhou(longitude: number, latitude: number) {
  return longitude >= 112.8 && longitude <= 113.9 && latitude >= 22.6 && latitude <= 23.9
}

function poiLocation(poi: any): [number, number] | null {
  const location = poi?.location
  if (!location) return null
  const lng = Number(typeof location.getLng === 'function' ? location.getLng() : location.lng)
  const lat = Number(typeof location.getLat === 'function' ? location.getLat() : location.lat)
  if (!Number.isFinite(lng) || !Number.isFinite(lat)) return null
  return [lng, lat]
}

function classify(typeCode: string) {
  if (typeCode.startsWith('2003')) return 'PUBLIC_TOILET'
  if (typeCode.startsWith('0601')) return 'BUILDING_TOILET'
  return 'OTHER'
}

function runSearch(AMap: any, options: Record<string, unknown>, keyword: string, center: [number, number] | null, radius: number): Promise<any[]> {
  return new Promise((resolve) => {
    let settled = false
    const finish = (list: any[]) => { if (!settled) { settled = true; resolve(list) } }
    const extract = (status: string, result: any) =>
      finish(status === 'complete' ? ((result?.poiList?.pois as any[]) || []) : [])
    const search = new AMap.PlaceSearch(options)
    const timer = window.setTimeout(() => {
      try {
        search.search(keyword || '公共设施', (status: string, result: any) => extract(status, result))
      } catch { finish([]) }
    }, 9000)
    try {
      if (center) {
        search.searchNearBy(keyword, new AMap.LngLat(center[0], center[1]), radius, (status: string, result: any) => {
          window.clearTimeout(timer)
          extract(status, result)
        })
      } else {
        search.search(keyword, (status: string, result: any) => {
          window.clearTimeout(timer)
          extract(status, result)
        })
      }
    } catch (error) {
      window.clearTimeout(timer)
      finish([])
    }
  })
}

async function resolveOne(AMap: any, station: Station): Promise<ResolvedCoordinate | null> {
  const base = { type: '150500', city: '广州', cityLimit: true, pageSize: 5, extensions: 'base' }
  const keywords = [station.stationName + '地铁站', '广州地铁' + station.stationName + '站', station.stationName]
  for (const keyword of keywords) {
    const pois = await runSearch(AMap, base, keyword, null, 0)
    for (const poi of pois) {
      const point = poiLocation(poi)
      if (!point || !withinGuangzhou(point[0], point[1])) continue
      return {
        stationId: station.id,
        stationName: station.stationName,
        longitude: point[0],
        latitude: point[1],
        matchedName: String(poi.name || keyword),
        address: String(typeof poi.address === 'string' ? poi.address : ''),
      }
    }
    await sleep(80)
  }
  return null
}

/** 逐个解析站点坐标（GCJ02）。高德 JS API 有并发与配额限制，这里串行并留间隔。 */
export async function resolveStationCoordinates(
  stations: Station[],
  onProgress?: (done: number, total: number, current: string) => void,
): Promise<{ items: ResolvedCoordinate[]; failed: CoordFailure[] }> {
  const AMap = await ensureAMap()
  const items: ResolvedCoordinate[] = []
  const failed: CoordFailure[] = []
  for (const station of stations) {
    onProgress?.(items.length + failed.length, stations.length, station.stationName)
    const resolved = await resolveOne(AMap, station)
    if (resolved) items.push(resolved)
    else failed.push({ stationId: station.id, stationName: station.stationName, reason: '未检索到该站的地铁站兴趣点' })
    await sleep(140)
  }
  onProgress?.(stations.length, stations.length, '')
  return { items, failed }
}

export function haversineMeters(from: [number, number], to: [number, number]) {
  const earthRadius = 6371000
  const toRad = (value: number) => (value * Math.PI) / 180
  const dLat = toRad(to[1] - from[1])
  const dLng = toRad(to[0] - from[0])
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(from[1])) * Math.cos(toRad(to[1])) * Math.sin(dLng / 2) ** 2
  return 2 * earthRadius * Math.asin(Math.sqrt(a))
}

/** 业务固定检索半径，米。前端备用检索同样不得放大到 500 米以上。 */
export const SEARCH_RADIUS_METERS = 500

/** 站外厕所：优先按类目做半径检索，失败时退回关键词检索，最后按直线距离严格过滤。 */
export async function searchNearbyToilets(
  center: [number, number],
  radius = SEARCH_RADIUS_METERS,
  types = '200300|060100',
): Promise<BrowserPoi[]> {
  const AMap = await ensureAMap()
  const limit = Math.min(Math.max(Math.round(radius) || SEARCH_RADIUS_METERS, 1), SEARCH_RADIUS_METERS)
  const options = { type: types, city: '广州', cityLimit: true, pageSize: 25, extensions: 'all' }
  let pois = await runSearch(AMap, options, '', center, limit)
  if (!pois.length) {
    pois = await runSearch(AMap, { ...options, type: '' }, '公共厕所', center, limit)
  }
  const mapped: BrowserPoi[] = []
  for (const poi of pois) {
    const point = poiLocation(poi)
    if (!point) continue
    const distance = haversineMeters(center, point)
    // 严格边界：超过 500 米的候选不能作为符合条件的站外厕所。
    if (distance > limit) continue
    const typeCode = String(poi.typecode || '')
    mapped.push({
      amapId: String(poi.id || point.join(',')),
      name: String(poi.name || '未命名厕所'),
      address: String(typeof poi.address === 'string' ? poi.address : (poi.address as any)?.join?.('') || ''),
      longitude: point[0],
      latitude: point[1],
      distanceMeters: Math.round(distance),
      typeCode,
      typeName: String(typeof poi.type === 'string' ? poi.type : ''),
      poiKind: classify(typeCode),
    })
  }
  return mapped.sort((left, right) => left.distanceMeters - right.distanceMeters)
}

const EARTH_A = 6378245.0
const EARTH_EE = 0.00669342162296594323

function transformLat(x: number, y: number) {
  let ret = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  ret += ((20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2) / 3
  ret += ((20 * Math.sin(y * Math.PI) + 40 * Math.sin((y / 3) * Math.PI)) * 2) / 3
  ret += ((160 * Math.sin((y / 12) * Math.PI) + 320 * Math.sin((y * Math.PI) / 30)) * 2) / 3
  return ret
}

function transformLng(x: number, y: number) {
  let ret = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  ret += ((20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2) / 3
  ret += ((20 * Math.sin(x * Math.PI) + 40 * Math.sin((x / 3) * Math.PI)) * 2) / 3
  ret += ((150 * Math.sin((x / 12) * Math.PI) + 300 * Math.sin((x / 30) * Math.PI)) * 2) / 3
  return ret
}

/** 浏览器定位是 WGS84，高德是 GCJ02，排序前必须换算，否则整体偏 300-600 米。 */
export function wgs84ToGcj02(lng: number, lat: number): [number, number] {
  if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) return [lng, lat]
  const x = lng - 105.0
  const y = lat - 35.0
  let dLat = transformLat(x, y)
  let dLng = transformLng(x, y)
  const radLat = (lat / 180) * Math.PI
  let magic = Math.sin(radLat)
  magic = 1 - EARTH_EE * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180) / (((EARTH_A * (1 - EARTH_EE)) / (magic * sqrtMagic * sqrtMagic * sqrtMagic)) * Math.PI)
  dLng = (dLng * 180) / ((EARTH_A / sqrtMagic) * Math.cos(radLat) * Math.PI)
  return [lng + dLng, lat + dLat]
}

export interface PositionResult {
  position: [number, number] | null
  source: 'GPS' | 'FALLBACK'
  message: string
}

/** 取一次浏览器定位；拒绝授权、非 HTTPS 或超时都回退到调用方给的默认点。 */
export function locateUser(fallback: [number, number], timeoutMs = 8000): Promise<PositionResult> {
  return new Promise((resolve) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      resolve({ position: fallback, source: 'FALLBACK', message: '该浏览器不支持定位，已按地铁站位置计算距离。' })
      return
    }
    let settled = false
    const finish = (result: PositionResult) => {
      if (!settled) {
        settled = true
        resolve(result)
      }
    }
    const timer = window.setTimeout(() => {
      finish({ position: fallback, source: 'FALLBACK', message: '定位超时，已按地铁站位置计算距离。' })
    }, timeoutMs)
    navigator.geolocation.getCurrentPosition(
      (coords) => {
        window.clearTimeout(timer)
        const converted = wgs84ToGcj02(coords.coords.longitude, coords.coords.latitude)
        finish({ position: converted, source: 'GPS', message: '已使用手机定位计算距离。' })
      },
      (error) => {
        window.clearTimeout(timer)
        const reason = error.code === 1 ? '定位权限被拒绝' : '定位失败'
        finish({ position: fallback, source: 'FALLBACK', message: reason + '，已按地铁站位置计算距离（手机用 http 访问时浏览器会禁用定位）。' })
      },
      { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 60000 },
    )
  })
}
