import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import RouteGuide from '../components/RouteGuide.vue'
import type { FacilityRoute } from '../types'

const routes: FacilityRoute[] = [{
  id: 1,
  routeName: 'B出入口到站厅厕所',
  routeType: 'IN_STATION',
  startPointDesc: '昌岗站B出入口',
  endPointDesc: '站厅层厕所',
  routeStatus: 'PUBLISHED',
  verifiedAt: '2026-12-23T09:00:00',
  steps: [
    { stepOrder: 1, instruction: '进闸后直行 20 米', direction: 'STRAIGHT', landmark: '客服中心', floorDesc: '站厅', distanceDesc: null, stepNote: null, photoUrl: '/api/v1/media/MA1', photoStatus: 'APPROVED' },
    { stepOrder: 2, instruction: '右转到达厕所', direction: 'RIGHT', landmark: null, floorDesc: null, distanceDesc: null, stepNote: null, photoUrl: null, photoStatus: 'NO_PHOTO' },
  ],
}]

describe('站内路线', () => {
  it('没有已发布路线时提示待采集，而不是显示空白', () => {
    const wrapper = mount(RouteGuide, { props: { routes: [] } })
    expect(wrapper.text()).toContain('还没有已发布')
  })

  it('按步推进并在最后一步停止', async () => {
    const wrapper = mount(RouteGuide, { props: { routes } })
    expect(wrapper.text()).toContain('第 1 步 / 共 2 步')
    await wrapper.get('.step-actions .primary-button').trigger('click')
    expect(wrapper.text()).toContain('第 2 步 / 共 2 步')
    expect(wrapper.text()).toContain('已到达')
  })

  it('第一步时上一步不可点，不会越界', async () => {
    const wrapper = mount(RouteGuide, { props: { routes } })
    const prev = wrapper.get('.step-actions .ghost-button')
    expect((prev.element as HTMLButtonElement).disabled).toBe(true)
    await prev.trigger('click')
    expect(wrapper.text()).toContain('第 1 步')
  })

  it('照片未通过隐私审核时明确提示，不显示空图', () => {
    const pending = [{ ...routes[0], steps: [{ ...routes[0].steps[0], photoUrl: null, photoStatus: 'PRIVACY_PENDING' }] }]
    const wrapper = mount(RouteGuide, { props: { routes: pending } })
    expect(wrapper.text()).toContain('尚未通过隐私审核')
    expect(wrapper.find('img').exists()).toBe(false)
  })
})
