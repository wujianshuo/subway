import { describe, expect, it } from 'vitest'
import { categoriesOf, declaredTags, groupByCategory, sortGroupItems } from '../services/facilityTags'


describe('分类分组', () => {
  const baby = { tags: ['BABY_CARE_ROOM', 'FEMALE_TOILET'], tagsConfirmed: true }
  const both = { tags: ['MALE_TOILET', 'FEMALE_TOILET'], tagsConfirmed: false }
  const none = { tags: [], tagsConfirmed: false }

  it('无标签落入类型待核实', () => {
    const groups = groupByCategory([none])
    expect(groups).toHaveLength(1)
    expect(groups[0].key).toBe('UNLABELLED')
    expect(groups[0].label).toBe('类型待核实')
  })

  it('一个点位可以同时进多个分类', () => {
    const groups = groupByCategory([both])
    const keys = groups.map((g) => g.key)
    expect(keys).toContain('MALE_TOILET')
    expect(keys).toContain('FEMALE_TOILET')
    expect(groups.every((g) => g.confirmed === false)).toBe(true)
  })

  it('空分类不输出，避免满屏零', () => {
    const groups = groupByCategory([baby])
    expect(groups.map((g) => g.key)).toEqual(['BABY_CARE_ROOM', 'FEMALE_TOILET'])
  })

  it('分类优先级：母婴室排在普通男女厕之前', () => {
    const groups = groupByCategory([baby, both])
    expect(groups[0].key).toBe('BABY_CARE_ROOM')
  })

  it('groupsOf 无标签时返回待核实', () => {
    expect(categoriesOf(none)[0].key).toBe('UNLABELLED')
    expect(declaredTags({})).toEqual([])
  })

  it('组内排序站内优先、距离升序', () => {
    const a = { tags: ['MALE_TOILET'], scope: 'OUTSIDE_STATION', stationMeters: 120 }
    const b = { tags: ['MALE_TOILET'], scope: 'IN_STATION', stationMeters: null }
    const c = { tags: ['MALE_TOILET'], scope: 'OUTSIDE_STATION', stationMeters: 40 }
    const sorted = sortGroupItems([a, b, c])
    expect(sorted.map((x) => x.stationMeters)).toEqual([null, 40, 120])
  })
})
