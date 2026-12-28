import { describe, expect, it } from 'vitest'

import {
  MAX_DEVICE_AGE_MS,
  NavigationOriginState,
  RECENTER_DELAY_MS,
  RECENTER_TOLERANCE_METERS,
  haversineMeters,
  isFinitePoint,
} from '../services/locationModel'

/** 公园前站坐标，与后端 NearbyRadiusIT 用同一组数字，便于核对两侧一致。 */
const STATION = { longitude: 113.264183, latitude: 23.125419 }

describe('导航起点', () => {
  it('选定站点后立即得到固定锚点，未取到定位也不影响', () => {
    const state = new NavigationOriginState()
    expect(state.navigationOrigin()).toBeNull()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: false })
    const origin = state.navigationOrigin()
    expect(origin?.kind).toBe('STATION_ANCHOR')
    expect(origin?.point).toEqual(STATION)
    expect(state.searchCenter()).toEqual(STATION)
  })

  it('没有核实围栏时按 1 公里阈值决定起点', () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: false, geofenceRadiusMeters: null })
    // 约 716 米，在 1 公里内：采用手机真实位置，步行路线更准
    state.setDeviceLocation({
      longitude: STATION.longitude + 0.007, latitude: STATION.latitude,
      accuracyMeters: 60, capturedAt: Date.now(), coordinateSystem: 'GCJ02',
    })
    expect(state.navigationOrigin()?.kind).toBe('DEVICE_NEAR_STATION')
    expect(state.navigationOrigin()?.label).toBe('我的位置')
    // 约 2 公里，超出 1 公里：回退站点固定坐标
    state.setDeviceLocation({
      longitude: STATION.longitude + 0.02, latitude: STATION.latitude,
      accuracyMeters: 60, capturedAt: Date.now(), coordinateSystem: 'GCJ02',
    })
    const origin = state.navigationOrigin()
    expect(origin?.kind).toBe('STATION_ANCHOR')
    expect(origin?.point).toEqual(STATION)
    // 无论走哪条分支，站点锚点与检索圆心都不被手机定位改写
    expect(state.stationAnchor).toMatchObject(STATION)
    expect(state.searchCenter()).toEqual(STATION)
  })

  it('围栏内且精度合格才允许用真实位置', () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true, geofenceRadiusMeters: 150 })
    state.setDeviceLocation({ longitude: 113.264500, latitude: 23.125500, accuracyMeters: 20, capturedAt: Date.now(), coordinateSystem: 'GCJ02' })
    expect(state.navigationOrigin()?.kind).toBe('DEVICE_IN_FENCE')
  })

  it('精度不足、超出围栏、定位过期都回退站点锚点', () => {
    const now = Date.now()
    const build = (patch: Record<string, unknown>) => {
      const state = new NavigationOriginState()
      state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true, geofenceRadiusMeters: 150 })
      state.setDeviceLocation({
        longitude: 113.264500, latitude: 23.125500, accuracyMeters: 20, capturedAt: now, coordinateSystem: 'GCJ02',
        ...patch,
      } as never)
      return state.navigationOrigin(now)?.kind
    }
    expect(build({ accuracyMeters: 400 })).toBe('STATION_ANCHOR')
    expect(build({ longitude: 113.30, latitude: 23.16 })).toBe('STATION_ANCHOR')
    expect(build({ capturedAt: now - MAX_DEVICE_AGE_MS - 1 })).toBe('STATION_ANCHOR')
    expect(build({ longitude: 0, latitude: 0 })).toBe('STATION_ANCHOR')
  })

  it('核实过的出入口优先于站点中心', () => {
    const state = new NavigationOriginState()
    state.setStation({
      stationId: 13, stationName: '公园前', ...STATION, verified: true, geofenceRadiusMeters: 150,
      entrance: { longitude: 113.264900, latitude: 23.125700, name: 'C出口' },
    })
    const origin = state.navigationOrigin()
    expect(origin?.kind).toBe('STATION_ENTRANCE')
    expect(origin?.label).toBe('C出口')
  })

  it('坐标未核实的站点不会启用出入口起点', () => {
    const state = new NavigationOriginState()
    state.setStation({
      stationId: 13, stationName: '公园前', ...STATION, verified: false,
      entrance: { longitude: 113.264900, latitude: 23.125700 },
    })
    expect(state.navigationOrigin()?.kind).toBe('STATION_ANCHOR')
  })
})

describe('三对象互不覆盖', () => {
  it('地图移动与回位不修改手机定位', () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true })
    state.setDeviceLocation({ longitude: 113.27, latitude: 23.13, accuracyMeters: 30, capturedAt: Date.now(), coordinateSystem: 'GCJ02' })
    const before = { ...state.deviceLocation as object }
    state.markManualInteraction()
    state.setMapCenter({ longitude: 113.30, latitude: 23.16 }, { manual: true })
    state.setMapCenter(state.searchCenter())
    expect(state.deviceLocation).toEqual(before)
    expect(state.stationAnchor).toMatchObject(STATION)
  })

  it('手机定位刷新不改站点锚点', () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true })
    state.setDeviceLocation({ longitude: 113.9, latitude: 22.6, accuracyMeters: 8, capturedAt: Date.now(), coordinateSystem: 'GCJ02' })
    expect(state.stationAnchor).toMatchObject(STATION)
    expect(state.searchCenter()).toEqual(STATION)
  })

  it('切换站点重置地图中心与手动计时，保留设备定位', () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true })
    state.setDeviceLocation({ longitude: 113.27, latitude: 23.13, accuracyMeters: 10, capturedAt: Date.now(), coordinateSystem: 'GCJ02' })
    state.markManualInteraction()
    state.setMapCenter({ longitude: 113.5, latitude: 23.3 }, { manual: true })
    state.setStation({ stationId: 24, stationName: '嘉禾望岗', longitude: 113.289243, latitude: 23.23746, verified: true })
    expect(state.mapCenter).toEqual({ longitude: 113.289243, latitude: 23.23746 })
    expect(state.lastManualTime).toBeNull()
    expect(state.navigationOrigin()?.label).toBe('嘉禾望岗')
    expect(state.deviceLocation).not.toBeNull()
  })

  it('非法站点坐标直接拒绝，不允许生成假锚点', () => {
    const state = new NavigationOriginState()
    expect(() => state.setStation({ stationId: 1, stationName: '空站', longitude: 0, latitude: 0 }))
      .toThrow('站点坐标不可用')
    expect(state.stationAnchor).toBeNull()
  })
})

describe('三秒自动回位', () => {
  const withDrag = () => {
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true })
    const at = 1000000
    state.markManualInteraction(at)
    state.setMapCenter({ longitude: STATION.longitude + 0.01, latitude: STATION.latitude }, { manual: true, at })
    return state
  }

  it('未到 3 秒不回位', () => {
    expect(withDrag().shouldRecenter(1000000 + RECENTER_DELAY_MS - 1)).toBe(false)
  })

  it('超过 3 秒且中心仍偏离才回位', () => {
    expect(withDrag().shouldRecenter(1000000 + RECENTER_DELAY_MS + 1)).toBe(true)
  })

  it('中心已回到容差内不再重复回位', () => {
    const state = withDrag()
    state.setMapCenter({ longitude: STATION.longitude + 0.0001, latitude: STATION.latitude })
    expect(state.shouldRecenter(1000000 + RECENTER_DELAY_MS + 1)).toBe(false)
    expect(RECENTER_TOLERANCE_METERS).toBe(25)
  })

  it('点击标记取消计时后不会误回位', () => {
    const state = withDrag()
    state.cancelManualInteraction()
    expect(state.shouldRecenter(1000000 + RECENTER_DELAY_MS + 5000)).toBe(false)
  })

  it('程序化移动不算用户操作', () => {
    const state = withDrag()
    state.cancelManualInteraction()
    state.beginProgrammaticMove()
    state.markManualInteraction(2000000)
    state.setMapCenter({ longitude: STATION.longitude + 0.02, latitude: STATION.latitude }, { manual: true, at: 2000000 })
    expect(state.lastManualTime).toBeNull()
    expect(state.shouldRecenter(2000000 + RECENTER_DELAY_MS + 1)).toBe(false)
    state.endProgrammaticMove()
  })
})

describe('距离口径与后端一致', () => {
  it('同一点为零，0.0048 度约 491 米', () => {
    expect(haversineMeters(STATION, STATION)).toBe(0)
    expect(haversineMeters(STATION, { longitude: STATION.longitude + 0.0048, latitude: STATION.latitude }))
      .toBeCloseTo(490.85, 1)
  })

  it('无效坐标返回负一，isFinitePoint 挡掉 0,0', () => {
    expect(haversineMeters(STATION, { longitude: 0, latitude: 0 })).toBe(-1)
    expect(isFinitePoint({ longitude: 113.2, latitude: 95 })).toBe(false)
    expect(isFinitePoint(null)).toBe(false)
  })

  it('距你距离在定位过期后不再给出', () => {
    const now = Date.now()
    const state = new NavigationOriginState()
    state.setStation({ stationId: 13, stationName: '公园前', ...STATION, verified: true })
    state.setDeviceLocation({ longitude: 113.2646, latitude: 23.1255, accuracyMeters: 10, capturedAt: now, coordinateSystem: 'GCJ02' })
    expect(state.userDistance({ longitude: 113.2650, latitude: 23.1256 }, now)).toBeGreaterThan(0)
    expect(state.userDistance({ longitude: 113.2650, latitude: 23.1256 }, now + MAX_DEVICE_AGE_MS + 1)).toBeNull()
  })
})