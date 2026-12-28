/**
 * 导航资格。四级判定与后端 V15 迁移一致。
 *
 * VERIFIED_ENTRANCE   本系统现场核实过的厕所入口，可精准导航。
 * POI_REFERENCE_ONLY  第三方地图标注的公共厕所，可导航到标注点，但界面必须说明这是地图标注。
 * BUILDING_CANDIDATE  商场等建筑内厕所线索，不能作为厕所导航目标。
 * NOT_NAVIGABLE       坐标不可靠或未核实，禁止导航。
 */

export const VERIFIED_ENTRANCE = 'VERIFIED_ENTRANCE'
export const POI_REFERENCE_ONLY = 'POI_REFERENCE_ONLY'
export const BUILDING_CANDIDATE = 'BUILDING_CANDIDATE'
export const NOT_NAVIGABLE = 'NOT_NAVIGABLE'

const LABELS: Record<string, string> = {
  VERIFIED_ENTRANCE: '已核实入口',
  POI_REFERENCE_ONLY: '地图标注点（未核实）',
  BUILDING_CANDIDATE: '建筑内线索',
  NOT_NAVIGABLE: '不可导航',
}

export interface Navigable {
  navEligibility?: string | null
  navigationReady?: boolean | null
}

export function eligibility(item: Navigable | null | undefined): string {
  const code = String(item?.navEligibility || NOT_NAVIGABLE).toUpperCase()
  return LABELS[code] ? code : NOT_NAVIGABLE
}

export function eligibilityLabel(item: Navigable | null | undefined): string {
  return LABELS[eligibility(item)]
}

/** 精准导航：只有本系统核实过的入口才允许。 */
export function precisionNavAllowed(item: Navigable | null | undefined): boolean {
  if (item?.navigationReady === false) return false
  return eligibility(item) === VERIFIED_ENTRANCE
}

/** 参考导航：第三方地图标注的公共厕所，允许导航到标注点，界面需注明未核实。 */
export function referenceNavAllowed(item: Navigable | null | undefined): boolean {
  return eligibility(item) === POI_REFERENCE_ONLY
}

export function canNavigate(item: Navigable | null | undefined): boolean {
  return precisionNavAllowed(item) || referenceNavAllowed(item)
}

export function navHint(item: Navigable | null | undefined): string {
  const code = eligibility(item)
  if (code === VERIFIED_ENTRANCE) return '终点为本项目现场核实过的厕所入口。'
  if (code === POI_REFERENCE_ONLY) return '终点是高德地图标注点，未经本项目核实，到场后请自行确认。'
  if (code === BUILDING_CANDIDATE) return '只知道厕所在这栋建筑里，不能当成厕所入口导航。'
  return '坐标未核实或来自模拟生成，不提供导航。'
}
