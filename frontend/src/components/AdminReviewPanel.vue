<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  adminErrorMessage,
  decideFragment,
  listDraftFacilities,
  listFragments,
  publishFacility,
  splitFragment,
} from '../services/adminApi'
import type { ReviewFragment } from '../types'

type FragmentForm = {
  facilityType: string
  facilityName: string
  locationDesc: string
  note: string
  splitText: string
}

const fragments = ref<ReviewFragment[]>([])
const drafts = ref<Array<{ id: number; facilityCode: string; facilityName: string; facilityType: string; locationDesc: string; verificationStatus: string; stationName: string }>>([])
const total = ref(0)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const forms = reactive<Record<number, FragmentForm>>({})

function formFor(item: ReviewFragment): FragmentForm {
  if (!forms[item.id]) {
    forms[item.id] = { facilityType: 'TOILET', facilityName: '', locationDesc: item.rawText, note: '', splitText: '' }
  }
  return forms[item.id]
}

async function loadData() {
  busy.value = true
  error.value = ''
  try {
    const [fragmentResult, draftResult] = await Promise.all([listFragments(), listDraftFacilities()])
    fragments.value = fragmentResult.items
    total.value = fragmentResult.total
    drafts.value = draftResult
    fragments.value.forEach(formFor)
  } catch (cause) {
    error.value = adminErrorMessage(cause, '读取审核数据失败。请确认已登录且账号具备审核权限。')
  } finally {
    busy.value = false
  }
}

async function createFacility(item: ReviewFragment) {
  const form = formFor(item)
  busy.value = true
  error.value = ''
  try {
    await decideFragment(item.id, {
      action: 'CREATE_FACILITY',
      facilityType: form.facilityType,
      facilityName: form.facilityName,
      locationDesc: form.locationDesc,
      note: form.note,
    })
    notice.value = '片段 ' + item.id + ' 已整理为设施草稿，尚未向乘客发布。审核人取自当前登录账号。'
    await loadData()
  } catch (cause) {
    error.value = adminErrorMessage(cause, '创建设施草稿失败。')
  } finally {
    busy.value = false
  }
}

async function excludeFragment(item: ReviewFragment) {
  const form = formFor(item)
  busy.value = true
  error.value = ''
  try {
    await decideFragment(item.id, {
      action: 'EXCLUDE',
      note: form.note || '经人工判断不属于厕所设施数据',
    })
    notice.value = '片段 ' + item.id + ' 已标记为排除。'
    await loadData()
  } catch (cause) {
    error.value = adminErrorMessage(cause, '处理失败。')
  } finally {
    busy.value = false
  }
}

async function saveSplit(item: ReviewFragment) {
  const form = formFor(item)
  const parts = form.splitText.split(/\r?\n/).map((part) => part.trim()).filter(Boolean)
  if (parts.length < 2) {
    error.value = '请在文本框中至少填写两行内容。'
    return
  }
  busy.value = true
  error.value = ''
  try {
    await splitFragment(item.id, parts, form.note)
    notice.value = '片段 ' + item.id + ' 已拆分为 ' + parts.length + ' 个新的待审核片段。'
    await loadData()
  } catch (cause) {
    error.value = adminErrorMessage(cause, '拆分失败。')
  } finally {
    busy.value = false
  }
}

async function publish(item: { id: number; facilityName: string }) {
  const verificationNote = window.prompt('请填写实地核实说明（核实日期、楼层、入口和现场标识）：')
  if (!verificationNote?.trim()) return
  if (!window.confirm('请确认该设施当前真实存在且位置已经实地核实。确认后将向乘客端开放。')) return
  busy.value = true
  error.value = ''
  try {
    await publishFacility(item.id, verificationNote.trim())
    notice.value = item.facilityName + ' 已发布。没有核实坐标时，乘客端不会出现厕所精准导航标记。'
    await loadData()
  } catch (cause) {
    error.value = adminErrorMessage(cause, '发布失败。')
  } finally {
    busy.value = false
  }
}

onMounted(loadData)
</script>

<template>
  <section class="admin-block">
    <div class="block-head">
      <div>
        <h3>原始资料人工审核</h3>
        <p>共 {{ total }} 条待审核片段。审核人由登录账号自动记录，不需要手填。</p>
      </div>
      <button class="secondary-button" :disabled="busy" @click="loadData">刷新</button>
    </div>
    <p v-if="error" class="admin-error">{{ error }}</p>
    <p v-if="notice" class="admin-notice">{{ notice }}</p>

    <div v-if="!fragments.length" class="empty-state">没有待审核片段。请先导入原始资料并生成片段。</div>
    <article v-for="item in fragments" :key="item.id" class="review-item">
      <div class="review-meta">
        <strong>{{ item.stationName || '未匹配站点' }} · 片段 {{ item.fragmentNo }}</strong>
        <span>{{ item.sourceDocumentDate || '来源日期未知' }} · {{ item.reviewStatus }}</span>
      </div>
      <blockquote class="raw-text">{{ item.rawText }}</blockquote>
      <p v-if="item.sourceUrl" class="source-link">
        <a :href="item.sourceUrl" target="_blank" rel="noreferrer">查看来源原文</a>
        <span v-if="item.sourcePageIndex !== null"> · PDF页索引 {{ item.sourcePageIndex }}</span>
      </p>
      <div class="review-form-grid">
        <label class="admin-field">
          <span>设施类型（人工判断）</span>
          <select v-model="formFor(item).facilityType">
            <option value="TOILET">普通厕所</option>
            <option value="ACCESSIBLE_TOILET">无障碍厕所</option>
            <option value="PUBLIC_TOILET">站外公共厕所</option>
            <option value="MOTHER_BABY_ROOM">母婴室</option>
          </select>
        </label>
        <label class="admin-field">
          <span>设施名称</span>
          <input v-model="formFor(item).facilityName" placeholder="例如：站厅女卫生间" />
        </label>
        <label class="admin-field full-width">
          <span>规范化位置描述</span>
          <textarea v-model="formFor(item).locationDesc" rows="2" />
        </label>
        <label class="admin-field full-width">
          <span>审核备注</span>
          <input v-model="formFor(item).note" placeholder="例如：原文同时含母婴室，需拆分后分别建档" />
        </label>
      </div>
      <div class="admin-actions">
        <button class="primary-button"
          :disabled="busy || !formFor(item).facilityName.trim() || !formFor(item).locationDesc.trim()"
          @click="createFacility(item)">整理为设施草稿</button>
        <button class="secondary-button" :disabled="busy" @click="excludeFragment(item)">排除该片段</button>
      </div>
      <details class="split-details">
        <summary>一条原文包含多个设施？手动拆分</summary>
        <label class="admin-field">
          <span>每行填写一个独立片段（至少两行）</span>
          <textarea v-model="formFor(item).splitText" rows="3" />
        </label>
        <button class="secondary-button" :disabled="busy" @click="saveSplit(item)">保存拆分结果</button>
      </details>
    </article>

    <div class="block-head">
      <div>
        <h3>待实地核实的设施草稿</h3>
        <p>草稿不会出现在乘客端；发布需要“设施发布”权限。</p>
      </div>
      <span class="count">{{ drafts.length }} 条</span>
    </div>
    <div v-if="!drafts.length" class="empty-state">暂无设施草稿。</div>
    <article v-for="item in drafts" :key="item.id" class="draft-item">
      <div>
        <strong>{{ item.stationName }} · {{ item.facilityName }}</strong>
        <p>{{ item.locationDesc }}</p>
        <small>{{ item.facilityType }} · {{ item.verificationStatus }}</small>
      </div>
      <button class="primary-button" :disabled="busy" @click="publish(item)">实地核实并发布</button>
    </article>
  </section>
</template>
