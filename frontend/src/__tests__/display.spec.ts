import { describe, expect, it, vi } from 'vitest'
import {
  amapNavigationUrl, debounce, facilityTypeLabel, formatDateTime, navigationDecision,
  operatingLabel, paidAreaLabel, triLabel, UNKNOWN,
} from '../utils/display'

describe('未核实数据的展示口径', () => {
  it('null 显示为未核实，不显示为无', () => {
    expect(triLabel(null)).toBe(UNKNOWN)
    expect(triLabel(undefined)).toBe(UNKNOWN)
    expect(triLabel(true)).toBe('有')
    expect(triLabel(false)).toBe('无')
  })

  it('未知状态保留原始含义', () => {
    expect(paidAreaLabel('UNKNOWN')).toBe('未核实')
    expect(paidAreaLabel(null)).toBe('未核实')
    expect(paidAreaLabel('IN')).toBe('付费区内')
    expect(operatingLabel('CLOSED')).toBe('已关闭')
    expect(facilityTypeLabel('MOTHER_BABY_ROOM')).toBe('母婴室')
  })
})

describe('导航判定', () => {
  it('没有核实坐标时不提供导航，也不把车站中心点当作厕所位置', () => {
    const decision = navigationDecision({ hasVerifiedNavigationTarget: false, targetLongitude: null, targetLatitude: null }, 3)
    expect(decision.mode).toBe('ROUTE_ONLY')
    expect(decision.hint).toContain('不提供地图导航')
  })

  it('导航目标是出入口时必须提示到站后按站内路线寻找', () => {
    const decision = navigationDecision({
      hasVerifiedNavigationTarget: true, targetLongitude: 113.27, targetLatitude: 23.13, targetType: 'STATION_EXIT',
    })
    expect(decision.mode).toBe('STATION_EXIT')
    expect(decision.hint).toContain('出入口')
  })

  it('有核实设施坐标时允许直接导航', () => {
    const decision = navigationDecision({
      hasVerifiedNavigationTarget: true, targetLongitude: 113.27, targetLatitude: 23.13, targetType: 'FACILITY',
    })
    expect(decision.mode).toBe('FACILITY')
  })
})

describe('高德导航链接', () => {
  it('生成步行导航并优先唤起 APP', () => {
    const url = new URL(amapNavigationUrl({ longitude: 113.27, latitude: 23.13, name: '站厅厕所' }))
    expect(url.origin + url.pathname).toBe('https://uri.amap.com/navigation')
    expect(url.searchParams.get('mode')).toBe('walk')
    expect(url.searchParams.get('coordinate')).toBe('gaode')
    expect(url.searchParams.get('callnative')).toBe('1')
    expect(url.searchParams.get('to')).toContain('113.27,23.13')
  })

  it('关闭唤起时改用网页导航参数', () => {
    const url = new URL(amapNavigationUrl({ longitude: 1, latitude: 2 }, 'walk', false))
    expect(url.searchParams.get('callnative')).toBe('0')
  })
})

describe('时间与搜索', () => {
  it('时间格式化保留到分钟', () => {
    expect(formatDateTime('2026-12-23T09:15:33')).toBe('2026-12-23 09:15')
    expect(formatDateTime(null)).toBe(UNKNOWN)
  })

  it('搜索防抖只执行最后一次', () => {
    vi.useFakeTimers()
    const spy = vi.fn()
    const run = debounce(spy, 300)
    run()
    run()
    run()
    vi.advanceTimersByTime(299)
    expect(spy).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    expect(spy).toHaveBeenCalledTimes(1)
    vi.useRealTimers()
  })
})
