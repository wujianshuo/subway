import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FeedbackForm from '../components/FeedbackForm.vue'

const submitMock = vi.fn()

vi.mock('../services/api', () => ({
  submitFeedback: (payload: unknown) => submitMock(payload),
  isCanceled: () => false,
  errorMessage: () => '提交失败',
}))

describe('乘客纠错提交', () => {
  beforeEach(() => submitMock.mockReset())

  it('说明少于5个字时不允许提交', () => {
    const wrapper = mount(FeedbackForm, { props: { stationId: 9, stationName: '昌岗' } })
    const button = wrapper.find('button')
    expect((button.element as HTMLButtonElement).disabled).toBe(true)
  })

  it('联系方式为非必填项', async () => {
    submitMock.mockResolvedValue({ feedbackId: 1, message: '已收到反馈' })
    const wrapper = mount(FeedbackForm, { props: { stationId: 9, stationName: '昌岗' } })
    await wrapper.find('textarea').setValue('站台往广州南站方向厕所检修中')
    await wrapper.find('button').trigger('click')
    await flushPromises()
    expect(submitMock).toHaveBeenCalledTimes(1)
    const payload = submitMock.mock.calls[0][0] as Record<string, unknown>
    expect(payload.contact).toBeUndefined()
    expect(payload.stationId).toBe(9)
    expect(wrapper.text()).toContain('已收到反馈')
  })

  it('未选择站点时不允许提交', () => {
    const wrapper = mount(FeedbackForm, { props: { stationId: null, stationName: '' } })
    const textarea = wrapper.find('textarea')
    return textarea.setValue('这里需要补充说明内容').then(() => {
      expect((wrapper.find('button').element as HTMLButtonElement).disabled).toBe(true)
    })
  })
})
