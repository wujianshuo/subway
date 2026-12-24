<script setup lang="ts">
import { computed, ref } from 'vue'
import { FEEDBACK_TYPES } from '../types'
import { errorMessage, isCanceled, submitFeedback } from '../services/api'

const props = defineProps<{ stationId: number | null; stationName: string; facilityId?: number | null; facilityName?: string | null }>()
const emit = defineEmits<{ (event: 'submitted'): void }>()

const feedbackType = ref('WRONG_LOCATION')
const content = ref('')
const contact = ref('')
const submitting = ref(false)
const done = ref('')
const error = ref('')

const canSubmit = computed(() => content.value.trim().length >= 5 && props.stationId !== null && !submitting.value)

async function send() {
  if (!canSubmit.value || props.stationId === null) return
  submitting.value = true
  error.value = ''
  try {
    const result = await submitFeedback({
      stationId: props.stationId,
      facilityId: props.facilityId ?? undefined,
      feedbackType: feedbackType.value,
      content: content.value.trim(),
      contact: contact.value.trim() || undefined,
      pageContext: 'station=' + props.stationId + (props.facilityId ? '&facility=' + props.facilityId : ''),
    })
    done.value = result.message || '已收到反馈'
    content.value = ''
    contact.value = ''
    emit('submitted')
  } catch (requestError) {
    if (!isCanceled(requestError)) error.value = errorMessage(requestError, '提交失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="feedback-form">
    <p class="feedback-note">
      信息不对？告诉我们实际看到的情况。反馈只进入人工审核队列，核实后才会更新正式信息。
      <span v-if="stationName">当前站点：{{ stationName }}<template v-if="facilityName"> · {{ facilityName }}</template></span>
    </p>
    <div v-if="done" class="feedback-done">{{ done }}</div>
    <div v-else>
      <label class="field">
        <span>问题类型</span>
        <select v-model="feedbackType">
          <option v-for="item in FEEDBACK_TYPES" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
      </label>
      <label class="field">
        <span>具体说明（至少5个字）</span>
        <textarea v-model="content" rows="3" maxlength="2000"
          placeholder="例如：站台层往广州南站方向的厕所正在检修，暂时无法使用。" />
      </label>
      <label class="field">
        <span>联系方式（可不填）</span>
        <input v-model="contact" maxlength="200" placeholder="手机号或邮箱，仅用于回访" />
      </label>
      <div v-if="error" class="error-message">{{ error }}</div>
      <button class="primary-button" :disabled="!canSubmit" @click="send">
        {{ submitting ? '正在提交……' : '提交反馈' }}
      </button>
    </div>
  </div>
</template>
