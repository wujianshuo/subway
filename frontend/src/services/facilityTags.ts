/**
 * 设施标签筛选。
 *
 * 标签一律来自后端下发的 tags，前端不从名称文本做任何推断。
 * 2026-12-28 负责人确认口径：官方资料明确标注的标签即可参与筛选，
 * 不再要求设施本身已完成实地核实；条目上的"未实地核实"标记与导航资格由
 * tagsConfirmed / navEligibility 单独控制，两者互不影响。
 * 没有标签的设施仍归入"类型待核实"，不出现在任何分类筛选里。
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
  return declaredTags(item).length === 0
}

export function matchesTab(item: Taggable, tab: GenderTab): boolean {
  if (tab === 'ALL') return true
  // 用声明标签筛选：官方资料写了什么就按什么分类，是否已实地核实由徽标单独提示。
  const tags = declaredTags(item)
  if (!tags.length) return false
  const wanted = TAB_TAGS[tab]
  return wanted.some((tag) => tags.indexOf(tag) >= 0)
}

export function tagLabels(item: Taggable): string[] {
  // 与筛选口径保持一致：按资料声明的标签显示，是否已实地核实由调用方另加徽标
  return declaredTags(item).map((tag) => TAG_LABELS[tag] || tag)
}

/**
 * 分类分组。一个点位可以有多个标签，会同时出现在对应的多个分类里——
 * 例如男女分设的同处卫生间会同时进男厕和女厕，这是事实而不是重复计数。
 * 没有任何明确标签的点位统一落在类型待核实，不做名称推断。
 */
export interface CategoryDef {
  key: string
  label: string
  icon: string
}

export const CATEGORIES: CategoryDef[] = [
  { key: 'BABY_CARE_ROOM', label: '母婴室', icon: 'baby' },
  { key: 'FAMILY_TOILET', label: '第三卫生间', icon: 'family' },
  { key: 'ACCESSIBLE_TOILET', label: '无障碍卫生间', icon: 'accessible' },
  { key: 'MALE_TOILET', label: '男厕', icon: 'toilet' },
  { key: 'FEMALE_TOILET', label: '女厕', icon: 'toilet' },
]

export const UNLABELLED: CategoryDef = { key: 'UNLABELLED', label: '类型待核实', icon: 'alert' }

export interface CategoryGroup<T extends Taggable = Taggable> extends CategoryDef {
  items: T[]
  /** 组内是否至少有一个已核实标签，用于区分资料标注与已核实。 */
  confirmed: boolean
}

export function declaredTags(item: Taggable): string[] {
  const list = (item && item.tags) || []
  return list.filter((tag) => typeof tag === 'string' && tag.length > 0)
}

/** 返回该点位命中的分类定义；无标签时返回待核实分组。 */
export function categoriesOf(item: Taggable): CategoryDef[] {
  const tags = declaredTags(item)
  const hit = CATEGORIES.filter((cat) => tags.indexOf(cat.key) >= 0)
  return hit.length ? hit : [UNLABELLED]
}

export function groupByCategory<T extends Taggable>(items: T[]): Array<CategoryGroup<T>> {
  const groups: Array<CategoryGroup<T>> = CATEGORIES.map((cat) => ({ ...cat, items: [] as T[], confirmed: false }))
  const other: CategoryGroup<T> = { ...UNLABELLED, items: [] as T[], confirmed: false }
  items.forEach((item) => {
    const keys = declaredTags(item)
    let placed = false
    groups.forEach((group) => {
      if (keys.indexOf(group.key) >= 0) {
        group.items.push(item)
        if (item.tagsConfirmed === true) group.confirmed = true
        placed = true
      }
    })
    if (!placed) {
      other.items.push(item)
      if (item.tagsConfirmed === true) other.confirmed = true
    }
  })
  const filled = groups.filter((group) => group.items.length > 0)
  return other.items.length ? filled.concat(other) : filled
}

/** 分组内仍按站内优先、距站点升序，与清单口径保持一致。 */
export function sortGroupItems<T extends { scope?: string; stationMeters?: number | null }>(items: T[]): T[] {
  const rank = (scope?: string) => (scope === 'IN_STATION' ? 0 : scope === 'SUSPECTED_IN_STATION' ? 1 : scope === 'OUTSIDE_STATION' ? 2 : 3)
  return items.slice().sort((left, right) => {
    if (rank(left.scope) !== rank(right.scope)) return rank(left.scope) - rank(right.scope)
    const dl = left.stationMeters === null || left.stationMeters === undefined ? Number.MAX_SAFE_INTEGER : left.stationMeters
    const dr = right.stationMeters === null || right.stationMeters === undefined ? Number.MAX_SAFE_INTEGER : right.stationMeters
    return dl - dr
  })
}
