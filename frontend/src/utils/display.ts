// 展示口径工具。核心规则：未核实必须显示“未核实”，不能默认显示“有/无”。
export const UNKNOWN = '未核实'

export function triLabel(value: boolean | null | undefined, yes = '有', no = '无'): string {
  if (value === null || value === undefined) return UNKNOWN
  return value ? yes : no
}

export function triStateLabel(value: string | boolean | null | undefined, map: Record<string, string> = {}): string {
  if (value === null || value === undefined || value === '') return UNKNOWN
  if (typeof value === 'boolean') return value ? '有' : '无'
  return map[value] ?? map[String(value).toUpperCase()] ?? String(value)
}

const PAID_AREA: Record<string, string> = { IN: '付费区内', OUT: '付费区外', UNKNOWN }
const OPERATING: Record<string, string> = { OPEN: '正常使用', CLOSED: '已关闭', TEMPORARY_CLOSED: '暂停使用', UNKNOWN }
const FACILITY_TYPE: Record<string, string> = {
  TOILET: '厕所', PUBLIC_TOILET: '公共厕所', ACCESSIBLE_TOILET: '无障碍厕所', MOTHER_BABY_ROOM: '母婴室',
  STATION_TOILET: '车站卫生间', OUTSIDE_PUBLIC_TOILET: '站外市政公共卫生间',
  OUTSIDE_COMMERCIAL_TOILET: '站外商业场所卫生间', UNCLASSIFIED_MIXED: '混合设施描述（待分类）',
}

export function paidAreaLabel(value: string | null | undefined): string {
  return triStateLabel(value, PAID_AREA)
}

export function operatingLabel(value: string | null | undefined): string {
  return triStateLabel(value, OPERATING)
}

export function facilityTypeLabel(value: string | null | undefined): string {
  return triStateLabel(value, FACILITY_TYPE)
}

export interface NavDecision {
  mode: 'FACILITY' | 'STATION_EXIT' | 'ROUTE_ONLY' | 'NONE'
  label: string
  hint: string
}

/**
 * 导航判定。没有核实坐标时不允许拿站点中心点当厕所坐标；
 * 目标是出入口时必须提示乘客“到站口后再按站内路线寻找”。
 */
export function navigationDecision(
  facility: {
    hasVerifiedNavigationTarget?: boolean
    targetType?: string | null
    targetLongitude?: number | null
    targetLatitude?: number | null
    navTargetNote?: string | null
  } | null,
  routeCount = 0,
): NavDecision {
  if (!facility) {
    return { mode: 'NONE', label: '暂无可导航设施', hint: '请先选择站点和设施。' }
  }
  const hasTarget = Boolean(facility.hasVerifiedNavigationTarget)
    && facility.targetLongitude !== null && facility.targetLongitude !== undefined
    && facility.targetLatitude !== null && facility.targetLatitude !== undefined
  if (!hasTarget) {
    return {
      mode: routeCount > 0 ? 'ROUTE_ONLY' : 'NONE',
      label: routeCount > 0 ? '暂无核实坐标，使用站内指引' : '暂无核实导航目标',
      hint: routeCount > 0
        ? '该设施没有核实坐标，不提供地图导航。请按下方照片和文字路线寻找。'
        : '该设施尚未完成坐标核实，为避免带错路，暂不提供导航。',
    }
  }
  if (facility.targetType === 'STATION_EXIT' || facility.targetType === 'STATION_ENTRANCE') {
    return {
      mode: 'STATION_EXIT',
      label: '导航到出入口',
      hint: facility.navTargetNote || '地图只带你到已核实的出入口，进站后请按站内路线和照片找到厕所。',
    }
  }
  return {
    mode: 'FACILITY',
    label: '导航到设施',
    hint: facility.navTargetNote || '导航目标为已核实的设施位置。',
  }
}

/**
 * 导航点。经纬度一律用高德 GCJ02，与网页步行路线同源，不做坐标系二次换算。
 */
export interface NavPoint {
  longitude: number
  latitude: number
  name?: string | null
}

/** 起点名称缺省写法，界面与 URL 保持同一说法。 */
export const ORIGIN_FALLBACK_LABEL = '地铁站'

/**
 * 高德 URI API。必须显式带 from 起点：不写 from 时高德会用手机当前位置起算，
 * 与页面里画的"站点到厕所"步行路线不是同一条路。
 * callnative=1 优先唤起 APP，网页版仍可用作备用。
 */
export function amapNavigationUrl(
  target: NavPoint,
  origin?: NavPoint | null,
  mode: 'walk' | 'bus' = 'walk',
  callNative = true,
): string {
  const url = new URL('https://uri.amap.com/navigation')
  url.searchParams.set('to', target.longitude + ',' + target.latitude + ',' + (target.name || '目的地'))
  if (origin
    && Number.isFinite(origin.longitude) && Number.isFinite(origin.latitude)
    && !(origin.longitude === 0 && origin.latitude === 0)) {
    url.searchParams.set('from', origin.longitude + ',' + origin.latitude + ',' + (origin.name || ORIGIN_FALLBACK_LABEL))
  }
  url.searchParams.set('mode', mode)
  url.searchParams.set('src', 'metro2_toilet_finder')
  url.searchParams.set('coordinate', 'gaode')
  url.searchParams.set('callnative', callNative ? '1' : '0')
  return url.toString()
}

/**
 * 高德步行 H5 路线页，作为无法唤起 APP 时的备用方式。
 * 起点与 APP 用同一组坐标：有 origin 就写 flat/flon/fname，没有才退回"我的位置"。
 */
export function amapH5RouteUrl(target: NavPoint, origin?: NavPoint | null): string {
  const url = new URL('https://h5.amap.com/fscenter/maps/routes')
  if (origin
    && Number.isFinite(origin.longitude) && Number.isFinite(origin.latitude)
    && !(origin.longitude === 0 && origin.latitude === 0)) {
    url.searchParams.set('fname', origin.name || ORIGIN_FALLBACK_LABEL)
    url.searchParams.set('flat', String(origin.latitude))
    url.searchParams.set('flon', String(origin.longitude))
  } else {
    url.searchParams.set('fname', '我的位置')
  }
  url.searchParams.set('dname', target.name || '目的地')
  url.searchParams.set('dlat', String(target.latitude))
  url.searchParams.set('dlon', String(target.longitude))
  url.searchParams.set('type', '0')
  return url.toString()
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return UNKNOWN
  const text = String(value)
  const matched = text.match(/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})/)
  if (matched) return matched[1] + '-' + matched[2] + '-' + matched[3] + ' ' + matched[4] + ':' + matched[5]
  return text
}

export function debounce<A extends unknown[]>(fn: (...args: A) => void, wait = 300) {
  let timer: ReturnType<typeof setTimeout> | null = null
  return (...args: A) => {
    if (timer) clearTimeout(timer)
    timer = setTimeout(() => fn(...args), wait)
  }
}
