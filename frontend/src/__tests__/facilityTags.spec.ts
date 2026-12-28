import { describe, expect, it } from 'vitest'
import { confirmedTags, isTypeUnknown, matchesTab, tagLabels } from '../services/facilityTags'

describe('设施标签筛选', () => {
  const tagged = { tags: ['MALE_TOILET', 'ACCESSIBLE_TOILET'], tagsConfirmed: true }
  const baby = { tags: ['BABY_CARE_ROOM'], tagsConfirmed: true }
  const unconfirmed = { tags: ['FEMALE_TOILET'], tagsConfirmed: false }
  const none = { tags: [], tagsConfirmed: false }

  it('未标注类型的设施为待核实', () => {
    expect(isTypeUnknown(none)).toBe(true)
    expect(confirmedTags(none)).toEqual([])
  })

  it('全部标签下所有设施都出现', () => {
    expect(matchesTab(none, 'ALL')).toBe(true)
    expect(matchesTagNothing(tagged)).toBe(false)
  })

  it('男厕筛选只保留有男厕标签的设施', () => {
    expect(matchesTab(tagged, 'MEN')).toBe(true)
    expect(matchesTab(baby, 'MEN')).toBe(false)
    expect(matchesTab(none, 'MEN')).toBe(false)
  })

  it('未知类型不会因为兜底进入性别筛选', () => {
    expect(matchesTab(none, 'WOMEN')).toBe(false)
    expect(matchesTab(none, 'NURSING')).toBe(false)
    expect(matchesTab(none, 'ACCESSIBLE')).toBe(false)
  })

  it('官方标注但未实地核实的标签仍参与筛选', () => {
    // 2026-12-28 负责人确认口径：资料明确标注即可分类，是否已核实由徽标单独提示。
    expect(matchesTab(unconfirmed, 'WOMEN')).toBe(true)
    expect(tagLabels(unconfirmed)).toEqual(['女厕'])
    expect(unconfirmed.tagsConfirmed).toBe(false)
    expect(confirmedTags(unconfirmed)).toEqual([])
  })

  it('无障碍与第三卫生间共用一个筛选', () => {
    expect(matchesTab({ tags: ['FAMILY_TOILET'], tagsConfirmed: true }, 'ACCESSIBLE')).toBe(true)
    expect(matchesTab(baby, 'ACCESSIBLE')).toBe(false)
  })

  it('一个设施可以同时命中多个筛选', () => {
    const multi = { tags: ['FEMALE_TOILET', 'BABY_CARE_ROOM', 'FAMILY_TOILET'], tagsConfirmed: true }
    expect(matchesTab(multi, 'WOMEN')).toBe(true)
    expect(matchesTab(multi, 'NURSING')).toBe(true)
    expect(matchesTab(multi, 'ACCESSIBLE')).toBe(true)
    expect(matchesTab(multi, 'MEN')).toBe(false)
    expect(tagLabels(multi)).toEqual(['女厕', '母婴室', '第三卫生间'])
  })
})

/** 用于断言没有隐藏的兜底分支。 */
function matchesTagNothing(item: { tags?: string[]; tagsConfirmed?: boolean }) {
  return matchesTab(item, 'MEN') && confirmedTags(item).length === 0
}