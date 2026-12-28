/**
 * 导航定位模型。
 *
 * <p>把三个容易混淆的对象彻底分开：
 * - deviceLocation：手机真实定位，只用于"距你多远"的展示，不参与导航起点判定以外的任何计算；
 * - stationAnchor：用户所选地铁站的固定坐标，是导航起点与 500 米检索圆心的唯一来源；
 * - mapCenter：地图当前视觉中心，属于临时状态，超时后要能自动回到 stationAnchor。
 *
 * <p>规则：没有经过核实的站点地理围栏时，一律使用站点固定锚点，不允许凭 GPS 猜测用户在站内。
 * 自动回位与锚点恢复都不得改写 deviceLocation。
 */

export interface GeoPoint {
  longitude: number
  latitude: number
}

export interface StationAnchorInput extends GeoPoint {
  stationId: number
  stationName: string
  verified?: boolean
  geofenceRadiusMeters?: number | null
  entrance?: (GeoPoint & { name?: string }) | null
}

export interface DeviceLocation extends GeoPoint {
  accuracyMeters: number | null
  capturedAt: number
  coordinateSystem: 'GCJ02'
}

export type OriginKind = 'STATION_ANCHOR' | 'STATION_ENTRANCE' | 'DEVICE_IN_FENCE' | 'DEVICE_NEAR_STATION'

export interface NavigationOrigin {
  kind: OriginKind
  point: GeoPoint
  label: string
  reason: string
}

export const RECENTER_DELAY_MS = 3000
export const RECENTER_TOLERANCE_METERS = 25
export const MAX_USABLE_ACCURACY_METERS = 100
/**
 * 用手机的真实位置作为导航起点的最大允许偏差，米。
 * 没有核实过的站点地理围栏时按这一档判断：偏差 1 公里内认为人就在本站附近，
 * 用真实位置起算步行路线更准；超过 1 公里说明人不在本站，一律回退到站点固定坐标。
 * 该阈值由项目负责人 2026-12-28 明确指定。
 */
export const DEVICE_ORIGIN_MAX_DISTANCE_METERS = 1000
/** 允许采用手机定位的精度上限：阈值放宽到 1 公里时粗定位也可用。 */
export const DEVICE_ORIGIN_MAX_ACCURACY_METERS = 300
export const MAX_DEVICE_AGE_MS = 60000
export const SEARCH_RADIUS_METERS = 500

const EARTH_RADIUS = 6371000

/** 与后端 GeoMath 同公式同半径，保证前后端距离一致。 */
export function haversineMeters(from: GeoPoint, to: GeoPoint): number {
  const toRad = (value: number) => (value * Math.PI) / 180
  if (!isFinitePoint(from) || !isFinitePoint(to)) return -1
  const dLat = toRad(to.latitude - from.latitude)
  const dLng = toRad(to.longitude - from.longitude)
  const a = Math.sin(dLat / 2) ** 2
    + Math.cos(toRad(from.latitude)) * Math.cos(toRad(to.latitude)) * Math.sin(dLng / 2) ** 2
  return 2 * EARTH_RADIUS * Math.asin(Math.min(1, Math.sqrt(a)))
}

export function isFinitePoint(point: GeoPoint | null | undefined): boolean {
  return !!point
    && Number.isFinite(point.longitude) && Number.isFinite(point.latitude)
    && !(point.longitude === 0 && point.latitude === 0)
    && Math.abs(point.latitude) <= 90 && Math.abs(point.longitude) <= 180
}

export class NavigationOriginState {
  private anchor: StationAnchorInput | null = null
  private device: DeviceLocation | null = null
  private center: GeoPoint | null = null
  private manualAt: number | null = null
  private programmatic = false

  /** 切换站点：重置临时中心与手动计时，但保留手机定位结果。 */
  setStation(input: StationAnchorInput | null): void {
    if (input && !isFinitePoint(input)) {
      throw new Error('站点坐标不可用，无法设为导航锚点')
    }
    this.anchor = input || null
    this.center = input ? { longitude: input.longitude, latitude: input.latitude } : null
    this.manualAt = null
  }

  /** 只写设备位置。任何路径都不允许用它改写 stationAnchor。 */
  setDeviceLocation(location: DeviceLocation | null): void {
    this.device = location && isFinitePoint(location) ? location : null
  }

  setMapCenter(point: GeoPoint | null, options?: { manual?: boolean; at?: number }): void {
    this.center = point && isFinitePoint(point)
      ? { longitude: point.longitude, latitude: point.latitude }
      : null
    // 程序化移动（含 3 秒回位自身的 setCenter）不算用户操作，否则回位会再排一轮计时。
    if (options?.manual && !this.programmatic) {
      this.manualAt = options.at ?? Date.now()
    }
  }

  beginProgrammaticMove(): void { this.programmatic = true }
  endProgrammaticMove(): void { this.programmatic = false }
  isProgrammaticMove(): boolean { return this.programmatic }

  markManualInteraction(at = Date.now()): void {
    if (this.programmatic) return
    this.manualAt = at
  }

  /** 用户点击站点标记等正常操作，取消未到期的回位计时。 */
  cancelManualInteraction(): void {
    this.manualAt = null
  }

  get stationAnchor(): StationAnchorInput | null { return this.anchor }
  get deviceLocation(): DeviceLocation | null { return this.device }
  get mapCenter(): GeoPoint | null { return this.center }
  get lastManualTime(): number | null { return this.manualAt }

  /** 500 米检索圆心，永远是站点坐标，与手机定位无关。 */
  searchCenter(): GeoPoint | null {
    return this.anchor ? { longitude: this.anchor.longitude, latitude: this.anchor.latitude } : null
  }

  /** 距所选站点的直线距离。坐标无效时返回 null。 */
  distanceFromStation(point: GeoPoint | null | undefined): number | null {
    if (!this.anchor || !point || !isFinitePoint(point)) return null
    const value = haversineMeters(this.anchor, point)
    return value < 0 ? null : Math.round(value)
  }

  /**
   * 导航起点判定。顺序：核实出入口 → 阈值内的手机真实位置 → 站点固定坐标。
   *
   * 站点没有核实过的地理围栏时，按 1 公里阈值判断（负责人 2026-12-28 指定）：
   * 手机位置与所选站点偏差在阈值内，认为人就在本站附近，用真实位置起算步行路线更准；
   * 超出阈值说明人不在本站，一律回退站点固定坐标，避免把异地定位当起点。
   * 不论走哪条分支，stationAnchor 与 500 米检索圆心都不会被手机定位改写。
   */
  navigationOrigin(now = Date.now()): NavigationOrigin | null {
    if (!this.anchor) return null
    const name = this.anchor.stationName
    const anchorPoint: GeoPoint = { longitude: this.anchor.longitude, latitude: this.anchor.latitude }
    if (this.anchor.verified && this.anchor.entrance && isFinitePoint(this.anchor.entrance)) {
      return {
        kind: 'STATION_ENTRANCE',
        point: { longitude: this.anchor.entrance.longitude, latitude: this.anchor.entrance.latitude },
        label: this.anchor.entrance.name || (name + ' 出入口'),
        reason: '使用经过核实的公共出入口作为起点',
      }
    }
    const hasGeofence = typeof this.anchor.geofenceRadiusMeters === 'number' && this.anchor.geofenceRadiusMeters !== null
    const limit = hasGeofence ? (this.anchor.geofenceRadiusMeters as number) : DEVICE_ORIGIN_MAX_DISTANCE_METERS
    const fallback = (reason: string): NavigationOrigin => ({
      kind: 'STATION_ANCHOR', point: anchorPoint, label: name, reason,
    })
    const device = this.device
    if (!device) return fallback('未取得手机定位，按地铁站坐标起算')
    if (now - device.capturedAt > MAX_DEVICE_AGE_MS) return fallback('手机定位已超过 60 秒，按地铁站坐标起算')
    // 有核实围栏时要求更严的精度；只有 1 公里默认阈值时允许粗定位。
    const accuracyLimit = hasGeofence ? MAX_USABLE_ACCURACY_METERS : DEVICE_ORIGIN_MAX_ACCURACY_METERS
    if (device.accuracyMeters !== null && device.accuracyMeters > accuracyLimit) {
      return fallback('定位精度不足（约 ' + Math.round(device.accuracyMeters) + ' 米），按地铁站坐标起算')
    }
    const gap = haversineMeters(anchorPoint, device)
    if (gap < 0) return fallback('手机定位坐标无效，按地铁站坐标起算')
    if (gap > limit) {
      const shown = gap >= 1000 ? (gap / 1000).toFixed(1) + ' 公里' : Math.round(gap) + ' 米'
      return fallback('手机定位距本站约 ' + shown + '，超出允许范围，已按地铁站坐标起算')
    }
    return {
      kind: hasGeofence ? 'DEVICE_IN_FENCE' : 'DEVICE_NEAR_STATION',
      point: { longitude: device.longitude, latitude: device.latitude },
      label: '我的位置',
      reason: hasGeofence
        ? '手机定位在该站核实围栏内，按真实位置起算'
        : '手机定位距本站约 ' + Math.round(gap) + ' 米，在允许范围内，按真实位置起算',
    }
  }

  /** "距你多远"：只在拿到有效 GPS 时给出，拿不到就返回 null 由页面显示未获取。 */
  userDistance(point: GeoPoint | null | undefined, now = Date.now()): number | null {
    if (!this.device || !point || !isFinitePoint(point)) return null
    if (now - this.device.capturedAt > MAX_DEVICE_AGE_MS) return null
    const value = haversineMeters(this.device, point)
    return value < 0 ? null : Math.round(value)
  }

  /**
   * 3 秒回位判定：手动操作超过 RECENTER_DELAY_MS 且地图中心仍偏离锚点超过容差时为 true。
   * 程序化移动期间不判定，避免回位动作自己再触发一轮计时。
   */
  shouldRecenter(now = Date.now()): boolean {
    if (this.programmatic) return false
    if (!this.anchor || this.manualAt === null) return false
    if (now - this.manualAt < RECENTER_DELAY_MS) return false
    if (!this.center) return true
    return haversineMeters(this.center, this.anchor) > RECENTER_TOLERANCE_METERS
  }
}