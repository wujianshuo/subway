/**
 * 设施标签筛选。
 *
 * 只认后端下发的 tags 且 tagsConfirmed 为真的设施。后端不再从名称文本猜性别，
 * 因此这里也不做任何兜底推断：没有标签的设施一律算"类型待核实"，
 * 不出现在男厕、女厕、无障碍、母婴室筛选结果里。
 */

export type GenderTab = 'ALL' | 'MEN' | 'WOMEN' | 'ACCESSIBLE' | 'NURSING'

export const GENDER_TABS: { key: GenderTab; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'MEN', label: '男厕' },
  { key: 'WOMEN', label: '女厕' },
  { key: 'ACCESSIBLE', label: '无障碍/第三' },
  { key: 'NURSING', label: '母婴室' },
]

const TAB_TAGS: Record<Exclude<GenderTab, 'ALL'>, string[]> = {
  MEN: ['MALE_TOILET'],
  WOMEN: ['FEMALE_TOILET'],
  ACCESSIBLE: ['ACCESSIBLE_TOILET', 'FAMILY_TOILET'],
  NURSING: ['BABY_CARE_ROOM'],
}

export const TAG_LABELS: Record<string, string> = {
  MALE_TOILET: '男厕',
  FEMALE_TOILET: '女厕',
  BABY_CARE_ROOM: '母婴室',
  ACCESSIBLE_TOILET: '无障碍卫生间',
  FAMILY_TOILET: '第三卫生间',
}

export interface Taggable {
  tags?: string[] | null
  tagsConfirmed?: boolean | null
}

/** 已确认标签的设施才允许参与性别筛选。 */
export function confirmedTags(item: Taggable): string[] {
  if (!item || item.tagsConfirmed !== true) return []
  const list = item.tags || []
  return list.filter((tag) => typeof tag === 'string' && tag.length > 0)
}

export function isTypeUnknown(item: Taggable): boolean {
  return confirmedTags(item).length === 0
}

export function matchesTab(item: Taggable, tab: GenderTab): boolean {
  if (tab === 'ALL') return true
  const tags = confirmedTags(item)
  if (!tags.length) return false
  const wanted = TAB_TAGS[tab]
  return wanted.some((tag) => tags.indexOf(tag) >= 0)
}

export function tagLabels(item: Taggable): string[] {
  return confirmedTags(item).map((tag) => TAG_LABELS[tag] || tag)
}
