<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import {
  decideReviewFragment,
  getDraftFacilities,
  getReviewFragments,
  publishDraftFacility,
  splitReviewFragment,
  type DraftFacility,
  type ReviewFragment,
} from '../services/adminReviewApi'

type FragmentForm = {
  facilityType: string
  facilityName: string
  locationDesc: string
  reviewer: string
  note: string
  splitText: string
}

const token = ref('')
const reviewer = ref('管理员')
const fragments = ref<ReviewFragment[]>([])
const drafts = ref<DraftFacility[]>([])
const total = ref(0)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const forms = reactive<Record<number, FragmentForm>>({})
const hasToken = computed(() => token.value.trim().length > 0)

function formFor(item: ReviewFragment): FragmentForm {
  if (!forms[item.id]) {
    forms[item.id] = {
      facilityType: 'TOILET',
      facilityName: '',
      locationDesc: item.rawText,
      reviewer: reviewer.value,
      note: '',
      splitText: '',
    }
  }
  return forms[item.id]
}

async function loadData() {
  if (!hasToken.value) {
    error.value = '请输入管理令牌。令牌由项目管理员在后端环境变量 ADMIN_API_TOKEN 中设置。'
    return
  }
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    const [fragmentResult, draftResult] = await Promise.all([
      getReviewFragments(token.value.trim()),
      getDraftFacilities(token.value.trim()),
    ])
    fragments.value = fragmentResult.items
    total.value = fragmentResult.total
    drafts.value = draftResult
    fragments.value.forEach(formFor)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '读取审核数据失败，请检查令牌和后端服务。'
  } finally {
    busy.value = false
  }
}

async function createFacility(item: ReviewFragment) {
  const form = formFor(item)
  busy.value = true
  error.value = ''
  try {
    await decideReviewFragment(token.value.trim(), item.id, {
      action: 'CREATE_FACILITY',
      facilityType: form.facilityType,
      facilityName: form.facilityName,
      locationDesc: form.locationDesc,
      reviewer: form.reviewer || reviewer.value,
      note: form.note,
    })
    await loadData()
    notice.value = `片段 ${item.id} 已整理为设施草稿，尚未向乘客发布。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '创建设施草稿失败。'
  } finally {
    busy.value = false
  }
}

async function excludeFragment(item: ReviewFragment) {
  const form = formFor(item)
  busy.value = true
  error.value = ''
  try {
    await decideReviewFragment(token.value.trim(), item.id, {
      action: 'EXCLUDE', reviewer: form.reviewer || reviewer.value, note: form.note || '经人工判断不属于厕所设施数据',
    })
    await loadData()
    notice.value = `片段 ${item.id} 已标记为排除。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '处理失败。'
  } finally {
    busy.value = false
  }
}

async function splitFragment(item: ReviewFragment) {
  const form = formFor(item)
  const parts = form.splitText.split(/\r?\n/).map((part) => part.trim()).filter(Boolean)
  busy.value = true
  error.value = ''
  try {
    await splitReviewFragment(token.value.trim(), item.id, parts, form.reviewer || reviewer.value, form.note)
    await loadData()
    notice.value = `片段 ${item.id} 已拆分为 ${parts.length} 个新待审核片段。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '拆分失败。请至少输入两行。'
  } finally {
    busy.value = false
  }
}

async function publishFacility(item: DraftFacility) {
  const verificationNote = window.prompt('请填写实地核实说明（例如：核实日期、所在楼层、入口及现场标识）。')
  if (!verificationNote?.trim()) return
  const confirmed = window.confirm('请确认：该设施当前真实存在，类型和位置已经实地核实。确认后将对乘客端开放。')
  if (!confirmed) return
  busy.value = true
  error.value = ''
  try {
    await publishDraftFacility(token.value.trim(), item.id, reviewer.value, verificationNote.trim())
    await loadData()
    notice.value = `${item.facilityName} 已发布。没有已核实导航坐标时，乘客端不会显示厕所精准导航标记。`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '发布失败。'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="admin-review-page">
    <div class="admin-intro">
      <div class="eyebrow">ADMIN · DATA GOVERNANCE</div>
      <h1>厕所数据审核中心</h1>
      <p>先核对来源原文，再分类整理；分类完成只会生成草稿，实地核实后才允许发布。</p>
    </div>

    <section class="admin-card">
      <h2>管理访问</h2>
      <label class="admin-field">
        <span>管理令牌（不会自动保存）</span>
        <input v-model="token" type="password" autocomplete="off" placeholder="输入 ADMIN_API_TOKEN" />
      </label>
      <label class="admin-field">
        <span>审核人</span>
        <input v-model="reviewer" autocomplete="name" />
      </label>
      <button class="primary-button" :disabled="busy || !hasToken" @click="loadData">
        {{ busy ? '处理中…' : '加载待审核数据' }}
      </button>
      <p v-if="error" class="admin-error">{{ error }}</p>
      <p v-if="notice" class="admin-notice">{{ notice }}</p>
    </section>

    <section class="admin-card">
      <div class="admin-section-title">
        <div><h2>原始文本片段</h2><p>共 {{ total }} 条待审核片段</p></div>
      </div>
      <div v-if="!fragments.length" class="empty-state">暂无已加载的待审核片段。先导入原始资料并生成片段。</div>
      <article v-for="item in fragments" :key="item.id" class="review-item">
        <div class="review-meta">
          <strong>{{ item.stationName || '未匹配站点' }} · 片段 {{ item.fragmentNo }}</strong>
          <span>{{ item.sourceDocumentDate || '来源日期未知' }} · {{ item.reviewStatus }}</span>
        </div>
        <blockquote class="raw-text">{{ item.rawText }}</blockquote>
        <p class="source-link" v-if="item.sourceUrl">
          <a :href="item.sourceUrl" target="_blank" rel="noreferrer">查看来源原文</a>
          <span v-if="item.sourcePageIndex !== null">· PDF页索引 {{ item.sourcePageIndex }}</span>
        </p>
        <div class="review-form-grid">
          <label class="admin-field">
            <span>设施类型（人工选择）</span>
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
            <input v-model="formFor(item).note" placeholder="例如：原文同时包含母婴室，需拆分后分别建档" />
          </label>
        </div>
        <div class="admin-actions">
          <button class="primary-button" :disabled="busy || !formFor(item).facilityName.trim() || !formFor(item).locationDesc.trim()" @click="createFacility(item)">整理为设施草稿</button>
          <button class="secondary-button" :disabled="busy" @click="excludeFragment(item)">排除该片段</button>
        </div>
        <details class="split-details">
          <summary>一条原文包含多个设施？手动拆分</summary>
          <label class="admin-field">
            <span>每行填写一个独立片段（至少两行）</span>
            <textarea v-model="formFor(item).splitText" rows="3" placeholder="例如：\n女卫生间位于站台尾端\n母婴室位于站台尾端" />
          </label>
          <button class="secondary-button" :disabled="busy" @click="splitFragment(item)">保存拆分结果</button>
        </details>
      </article>
    </section>

    <section class="admin-card">
      <div class="admin-section-title"><div><h2>待实地核实的设施草稿</h2><p>草稿不会出现在乘客端</p></div><span>{{ drafts.length }} 条</span></div>
      <article v-for="item in drafts" :key="item.id" class="draft-item">
        <div><strong>{{ item.stationName }} · {{ item.facilityName }}</strong><p>{{ item.locationDesc }}</p><small>{{ item.facilityType }} · {{ item.verificationStatus }}</small></div>
        <button class="primary-button" :disabled="busy" @click="publishFacility(item)">实地核实并发布</button>
      </article>
      <div v-if="!drafts.length" class="empty-state">暂无设施草稿。</div>
    </section>
  </section>
</template>
