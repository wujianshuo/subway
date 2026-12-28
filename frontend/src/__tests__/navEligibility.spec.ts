import { describe, expect, it } from 'vitest'
import { canNavigate, eligibility, eligibilityLabel, navHint, precisionNavAllowed, referenceNavAllowed } from '../services/navEligibility'

describe('导航资格', () => {
  it('缺失字段按不可导航处理', () => {
    expect(eligibility({})).toBe('NOT_NAVIGABLE')
    expect(canNavigate({})).toBe(false)
    expect(precisionNavAllowed(undefined)).toBe(false)
  })

  it('只有已核实入口允许精准导航', () => {
    const verified = { navEligibility: 'VERIFIED_ENTRANCE' }
    const poi = { navEligibility: 'POI_REFERENCE_ONLY' }
    const building = { navEligibility: 'BUILDING_CANDIDATE' }
    expect(precisionNavAllowed(verified)).toBe(true)
    expect(precisionNavAllowed(poi)).toBe(false)
    expect(precisionNavAllowed(building)).toBe(false)
  })

  it('第三方地图标注只能作为参考导航', () => {
    const poi = { navEligibility: 'POI_REFERENCE_ONLY' }
    expect(referenceNavAllowed(poi)).toBe(true)
    expect(canNavigate(poi)).toBe(true)
    expect(eligibilityLabel(poi)).toContain('未核实')
    expect(navHint(poi)).toContain('未经本项目核实')
  })

  it('商场建筑候选不得当作厕所导航目标', () => {
    const building = { navEligibility: 'BUILDING_CANDIDATE' }
    expect(canNavigate(building)).toBe(false)
    expect(referenceNavAllowed(building)).toBe(false)
    expect(navHint(building)).toContain('建筑')
  })

  it('不认识的取值退回不可导航', () => {
    expect(eligibility({ navEligibility: 'WHATEVER' })).toBe('NOT_NAVIGABLE')
    expect(eligibility({ navEligibility: 'verified_entrance' })).toBe('VERIFIED_ENTRANCE')
  })

  it('navigationReady 为 false 时即便资格写错也不导航', () => {
    expect(precisionNavAllowed({ navEligibility: 'VERIFIED_ENTRANCE', navigationReady: false })).toBe(false)
  })
})