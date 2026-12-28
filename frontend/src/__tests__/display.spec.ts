import { describe, expect, it, vi } from 'vitest'
import {
  amapH5RouteUrl, amapNavigationUrl, debounce, facilityTypeLabel, formatDateTime, navigationDecision,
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
    const url = new URL(amapNavigationUrl({ longitude: 1, latitude: 2 }, null, 'walk', false))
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

describe('高德导航起点', () => {
  const target = { longitude: 113.2701, latitude: 23.1305, name: 'J出口公共厕所' }
  const origin = { longitude: 113.2642, latitude: 23.1254, name: '公园前' }

  it('URI 导航显式带上站点起点，不再用手机当前位置', () => {
    const url = new URL(amapNavigationUrl(target, origin))
    expect(url.searchParams.get("from")).toBe('113.2642,23.1254,公园前')
    expect(url.searchParams.get("to")).toBe('113.2701,23.1305,J出口公共厕所')
    expect(url.searchParams.get("coordinate")).toBe('gaode')
    expect(url.searchParams.get("mode")).toBe('walk')
    expect(url.searchParams.get("callnative")).toBe('1')
  })

  it('没有起点时才让高德自行取当前位置', () => {
    const url = new URL(amapNavigationUrl(target, null))
    expect(url.searchParams.has("from")).toBe(false)
  })

  it('网页备用路线与 APP 用同一组起终点', () => {
    const h5 = new URL(amapH5RouteUrl(target, origin))
    expect(h5.searchParams.get("flon")).toBe('113.2642')
    expect(h5.searchParams.get("flat")).toBe('23.1254')
    expect(h5.searchParams.get("fname")).toBe('公园前')
    expect(h5.searchParams.get("dlon")).toBe('113.2701')
    expect(h5.searchParams.get("dlat")).toBe('23.1305')
    const uri = new URL(amapNavigationUrl(target, origin))
    expect((uri.searchParams.get('from') ?? '').split(',').slice(0, 2).join(','))
      .toBe(h5.searchParams.get('flon') + ',' + h5.searchParams.get('flat'))
  })

  it('0,0 占位坐标不算有效起点', () => {
    const url = new URL(amapNavigationUrl(target, { longitude: 0, latitude: 0, name: '空' }))
    expect(url.searchParams.has("from")).toBe(false)
  })
})
