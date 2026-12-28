<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import AdminReviewPanel from './AdminReviewPanel.vue'
import {
  addStep, approveChange, changeDetail, createAccount, createChangeRequest, createRoute,
  currentProfile, decideFeedback, listAccounts, listAuditLogs, listChanges, listDataSources,
  listFeedback, listPhotos, listRoles, listRoutes, login, logout, publishRoute, rejectChange,
  resetAccountPassword, reviewDataSource, reviewPhoto, updateAccount, updateDataSource,
  unpublishRoute, uploadPhoto, adminErrorMessage, changePassword, listFacilities,
} from '../services/adminApi'
import type { AdminProfile } from '../types'

type TabKey = 'review' | 'changes' | 'routes' | 'sources' | 'feedback' | 'accounts'

const profile = ref<AdminProfile | null>(null)
const authError = ref('')
const notice = ref('')
const busy = ref(false)
const tab = ref<TabKey>('review')
const roles = ref<Array<{ code: string; label: string; permissions: string[] }>>([])

const loginForm = reactive({ username: '', password: '' })
const passwordForm = reactive({ current: '', next: '' })
const changes = ref<Array<Record<string, unknown>>>([])
const changeDetailCache = reactive<Record<number, unknown>>({})
const approveNote = reactive<Record<number, string>>({})
const facilities = ref<Array<Record<string, unknown>>>([])
const facilityId = ref<number | string>('')
const routes = ref<Array<Record<string, unknown>>>([])
const routeForm = reactive({ routeName: '', startPointDesc: '', routeType: 'IN_STATION' })
const stepForm = reactive({ instruction: '', direction: 'STRAIGHT', landmark: '', floorDesc: '', mediaAssetId: '' })
const photos = ref<Array<Record<string, unknown>>>([])
const photoTarget = reactive({ routeId: '' })
const previewPhoto = ref('')
const photoFile = ref<File | null>(null)
const privacyNote = reactive<Record<number, string>>({})
const sources = ref<Array<Record<string, unknown>>>([])
const sourceDraft = reactive<Record<string, string | boolean>>({})
const auditFilter = reactive({ username: '', action: '' })
const auditTotal = ref(0)
const auditActions = ['ADMIN_LOGIN', 'ADMIN_LOGOUT', 'ADMIN_ACCOUNT_CREATE', 'ADMIN_ACCOUNT_UPDATE',
  'ADMIN_PASSWORD_RESET', 'ADMIN_PASSWORD_CHANGE', 'FRAGMENT_DECISION', 'FRAGMENT_SPLIT',
  'FACILITY_PUBLISH', 'FACILITY_CHANGE_REQUEST', 'FACILITY_CHANGE_APPROVE', 'FACILITY_CHANGE_REJECT',
  'DATA_SOURCE_UPDATE', 'DATA_SOURCE_LICENSE_REVIEW', 'ROUTE_CREATE', 'ROUTE_STEP_ADD',
  'ROUTE_PUBLISH', 'MEDIA_UPLOAD', 'MEDIA_PRIVACY_REVIEW', 'FEEDBACK_DECISION', 'ACCESS_DENIED']

/** 点行后把该来源的当前值回填到表单，避免上次编辑残留被误存到另一个来源。 */
function selectSource(item: Record<string, unknown>) {
  sourceDraft.sourceId = String(item.id)
  sourceDraft.permissionStatus = String(item.permissionStatus || '')
  sourceDraft.displayAllowed = String(item.displayAllowed || '')
  sourceDraft.redistributionAllowed = String(item.redistributionAllowed || '')
  sourceDraft.autoCollectAllowed = String(item.autoCollectAllowed || '')
  sourceDraft.enabled = item.enabled ? 'true' : 'false'
  sourceDraft.attributionRequirement = String(item.attributionRequirement || '')
  sourceDraft.licenseReviewEvidence = String(item.licenseReviewEvidence || '')
  sourceDraft.notes = String(item.notes || '')
  authError.value = ''
}
const feedback = ref<Array<Record<string, unknown>>>([])
const feedbackDecision = reactive<Record<number, { decision: string; note: string }>>({})
const accounts = ref<Array<Record<string, unknown>>>([])
const accountForm = reactive({ username: '', displayName: '', roleCode: 'DATA_REVIEWER', password: '' })
const auditLogs = ref<Array<Record<string, unknown>>>([])
const changeRequest = reactive({ facilityId: '', changeType: 'UPDATE_REQUEST', reason: '', fields: '' })
const listFacilityError = ref('')

const loggedIn = computed(() => profile.value !== null)
const mustChange = computed(() => profile.value?.mustChangePassword === true)

async function refreshNotice(message: string) {
  notice.value = message
  await new Promise((resolve) => setTimeout(resolve, 0))
}

async function doLogin() {
  authError.value = ''
  busy.value = true
  try {
    profile.value = await login(loginForm.username.trim(), loginForm.password)
    if (!profile.value.mustChangePassword) await loadRoles()
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '登录失败，请检查账号和口令。')
  } finally {
    busy.value = false
  }
}

async function doChangePassword() {
  authError.value = ''
  busy.value = true
  try {
    const result = await changePassword(passwordForm.current, passwordForm.next)
    authError.value = ''
    profile.value = null
    passwordForm.current = ''
    passwordForm.next = ''
    notice.value = (result as { message?: string }).message ?? '口令已修改，请重新登录。'
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '口令修改失败。')
  } finally {
    busy.value = false
  }
}

async function restoreSession() {
  try {
    profile.value = await currentProfile()
    await loadRoles()
  } catch {
    profile.value = null
  }
}

async function loadRoles() {
  try {
    roles.value = await listRoles()
  } catch {
    roles.value = []
  }
}

async function doLogout() {
  try {
    await logout()
  } finally {
    profile.value = null
    loginForm.password = ''
  }
}

async function openTab(key: TabKey) {
  tab.value = key
  authError.value = ''
  try {
    if (key === 'changes') changes.value = (await listChanges('PENDING')).items
    if (key === 'routes') {
      facilities.value = (await listFacilities({ size: 50 })).items
    }
    if (key === 'sources') sources.value = await listDataSources()
    if (key === 'feedback') feedback.value = (await listFeedback('PENDING')).items
    if (key === 'accounts') {
      accounts.value = await listAccounts()
      await loadAuditLogs()
    }
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '该模块加载失败，可能是当前角色没有权限。')
  }
}

type DiffRow = { label: string; before: unknown; after: unknown }

function diffRows(changeId: number): DiffRow[] {
  const cached = changeDetailCache[changeId] as { diff?: DiffRow[] } | undefined
  return cached?.diff ?? []
}

async function showDiff(changeId: number) {
  changeDetailCache[changeId] = await changeDetail(changeId)
}

async function submitApprove(changeId: number) {
  try {
    await approveChange(changeId, approveNote[changeId] || '')
    await refreshNotice('变更已生效。涉及正式数据的修改已重新进入待核实状态。')
    changes.value = (await listChanges('PENDING')).items
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '审批失败。')
  }
}

async function submitReject(changeId: number) {
  if (!approveNote[changeId]?.trim()) {
    authError.value = '驳回必须填写原因。'
    return
  }
  try {
    await rejectChange(changeId, approveNote[changeId].trim())
    await refreshNotice('变更申请已驳回，原因已记录。')
    changes.value = (await listChanges('PENDING')).items
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '驳回失败。')
  }
}

async function submitChangeRequest() {
  authError.value = ''
  let proposal: Record<string, unknown> | undefined
  if (changeRequest.changeType === 'UPDATE_REQUEST') {
    try {
      proposal = JSON.parse(changeRequest.fields || '{}') as Record<string, unknown>
    } catch {
      authError.value = '变更内容必须是 JSON，例如 {"operating_status":"CLOSED"}'
      return
    }
  }
  try {
    const result = await createChangeRequest(Number(changeRequest.facilityId), {
      changeType: changeRequest.changeType,
      proposal,
      reason: changeRequest.reason.trim(),
    })
    await refreshNotice('变更申请已提交，等待发布审核。变更项 ' + (result.diff as unknown[]).length + ' 条。')
    changes.value = (await listChanges('PENDING')).items
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '提交变更申请失败。')
  }
}

function previewUrl(assetId: number) {
  return '/api/v1/admin/photo-assets/' + assetId + '/preview'
}

function pickPhoto(event: Event) {
  const input = event.target as HTMLInputElement
  photoFile.value = input.files && input.files.length ? input.files[0] : null
  listFacilityError.value = ''
}

async function loadRoutes() {
  if (!facilityId.value) {
    routes.value = []
    photos.value = []
    return
  }
  routes.value = await listRoutes(Number(facilityId.value))
  photos.value = await listPhotos({ facilityId: Number(facilityId.value) })
}

async function submitRoute() {
  if (!facilityId.value) {
    listFacilityError.value = '请先在上方选择设施。'
    return
  }
  try {
    await createRoute(Number(facilityId.value), {
      routeName: routeForm.routeName, routeType: routeForm.routeType, startPointDesc: routeForm.startPointDesc,
    })
    await refreshNotice('路线草稿已创建。')
    await loadRoutes()
  } catch (cause) {
    listFacilityError.value = adminErrorMessage(cause, '创建路线失败。')
  }
}

async function submitStep(routeId: number) {
  if (!stepForm.instruction.trim()) {
    listFacilityError.value = '请先填写该步骤的说明。'
    return
  }
  listFacilityError.value = ''
  try {
    await addStep(routeId, {
      instruction: stepForm.instruction,
      direction: stepForm.direction,
      landmark: stepForm.landmark || null,
      floorDesc: stepForm.floorDesc || null,
      mediaAssetId: stepForm.mediaAssetId ? Number(stepForm.mediaAssetId) : null,
    })
    stepForm.instruction = ''
    stepForm.landmark = ''
    stepForm.floorDesc = ''
    await loadRoutes()
  } catch (cause) {
    listFacilityError.value = adminErrorMessage(cause, '新增步骤失败。')
  }
}

async function submitPublishRoute(routeId: number, published: boolean) {
  try {
    const result = published ? await unpublishRoute(routeId) : await publishRoute(routeId)
    await refreshNotice(published ? '路线已撤回为草稿。' : String((result as { note?: string }).note ?? '路线已发布。'))
    await loadRoutes()
  } catch (cause) {
    listFacilityError.value = adminErrorMessage(cause, '发布状态修改失败。')
  }
}

async function submitPhoto() {
  if (!photoFile.value) {
    listFacilityError.value = '请先选择照片文件。'
    return
  }
  try {
    const result = await uploadPhoto(photoFile.value, {
      facilityId: facilityId.value ? Number(facilityId.value) : undefined,
      routeId: photoTarget.routeId ? Number(photoTarget.routeId) : undefined,
      sourceNote: '后台上传',
    })
    await refreshNotice(String(result.message))
    photoFile.value = null
    await loadRoutes()
  } catch (cause) {
    listFacilityError.value = adminErrorMessage(cause, '上传失败。')
  }
}

async function submitPrivacy(assetId: number, decision: string) {
  try {
    await reviewPhoto(assetId, decision, privacyNote[assetId] || '')
    await loadRoutes()
  } catch (cause) {
    listFacilityError.value = adminErrorMessage(cause, '隐私审核失败。')
  }
}

async function submitSource() {
  authError.value = ''
  try {
    const payload: Record<string, unknown> = {}
    Object.entries(sourceDraft).forEach(([key, value]) => {
      if (value !== '' && value !== null && value !== undefined) payload[key] = value
    })
    const sourceId = Number(payload.sourceId)
    delete payload.sourceId
    if (!sourceId) {
      authError.value = '请先在表格中选择要维护的来源。'
      return
    }
    if (payload.enabled !== undefined) payload.enabled = payload.enabled === 'true'
    await updateDataSource(sourceId, payload)
    await refreshNotice('来源许可信息已更新，核验人已记录为当前登录账号。')
    sources.value = await listDataSources()
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '更新来源失败。')
  }
}

async function submitSourceReview() {
  if (!sourceDraft.sourceId) {
    authError.value = '请先点击表格行选择来源。'
    return
  }
  if (!String(sourceDraft.licenseReviewEvidence || '').trim()) {
    authError.value = '请在“核验依据”里填写网址、文件名或日期后再记录核验。'
    return
  }
  try {
    await reviewDataSource(Number(sourceDraft.sourceId), String(sourceDraft.licenseReviewEvidence || ''))
    await refreshNotice('许可核验已记录。')
    sources.value = await listDataSources()
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '核验记录失败。')
  }
}

function decisionFor(id: number) {
  if (!feedbackDecision[id]) feedbackDecision[id] = { decision: 'NEED_FIELD_SURVEY', note: '' }
  return feedbackDecision[id]
}

async function submitFeedbackDecision(id: number) {
  const item = decisionFor(id)
  try {
    await decideFeedback(id, item.decision, item.note)
    feedback.value = (await listFeedback('PENDING')).items
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '处理反馈失败。')
  }
}

async function submitAccount() {
  try {
    await createAccount({ ...accountForm })
    await refreshNotice('账号已创建，首次登录需要修改口令。')
    accounts.value = await listAccounts()
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '创建账号失败。')
  }
}

async function loadAuditLogs() {
  try {
    const page = await listAuditLogs({
      username: auditFilter.username.trim() || undefined,
      action: auditFilter.action || undefined,
      size: 30,
    })
    auditLogs.value = page.items
    auditTotal.value = page.total
    authError.value = ''
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '日志加载失败。')
  }
}

async function toggleAccount(account: Record<string, unknown>) {
  const next = account.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await updateAccount(Number(account.id), { status: next })
    accounts.value = await listAccounts()
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '账号状态修改失败。')
  }
}

async function submitReset(account: Record<string, unknown>) {
  const password = window.prompt('为 ' + account.username + ' 设置新口令（至少12位，含字母和数字）：')
  if (!password) return
  try {
    await resetAccountPassword(Number(account.id), password)
    await refreshNotice('口令已重置，该账号需重新登录并修改口令。')
  } catch (cause) {
    authError.value = adminErrorMessage(cause, '重置口令失败。')
  }
}

onMounted(async () => {
  await restoreSession()
  if (profile.value?.mustChangePassword) tab.value = 'review'
})
</script>

<template>
  <section class="admin-console">
    <header class="admin-bar">
      <div>
        <h2>数据管理后台</h2>
        <div class="admin-eyebrow">ADMIN CONSOLE · 2 号线</div>
      </div>
      <div v-if="loggedIn" class="admin-bar-right">
        <span class="admin-session-badge">{{ profile?.roleLabel }}</span>
        <span class="admin-session-line">{{ profile?.displayName }}</span>
        <button class="ghost-button btn-sm" @click="doLogout">退出登录</button>
      </div>
    </header>

    <div v-if="!loggedIn" class="auth-card">
      <h3>登录</h3>
      <p class="muted">使用管理员账号登录。口令通过 HttpOnly 会话 Cookie 保存，不写入浏览器存储。</p>
      <label class="admin-field"><span>登录名</span><input v-model="loginForm.username" autocomplete="username" /></label>
      <label class="admin-field"><span>口令</span><input v-model="loginForm.password" type="password" autocomplete="current-password" /></label>
      <p v-if="authError" class="admin-error">{{ authError }}</p>
      <button class="primary-button" :disabled="busy || !loginForm.username || !loginForm.password" @click="doLogin">
        {{ busy ? '正在登录……' : '登录管理后台' }}
      </button>
    </div>

    <div v-else-if="mustChange" class="auth-card">
      <h3>请先修改初始口令</h3>
      <p class="muted">修改后需要重新登录，其他会话会同时失效。</p>
      <label class="admin-field"><span>当前口令</span><input v-model="passwordForm.current" type="password" autocomplete="current-password" /></label>
      <label class="admin-field"><span>新口令</span><input v-model="passwordForm.next" type="password" autocomplete="new-password" placeholder="至少12位，包含字母和数字" /></label>
      <p v-if="authError" class="admin-error">{{ authError }}</p>
      <p v-if="notice" class="admin-notice">{{ notice }}</p>
      <button class="primary-button" :disabled="busy" @click="doChangePassword">修改口令</button>
    </div>

    <template v-else>
      <p v-if="notice" class="admin-notice">{{ notice }}</p>
      <p v-if="authError" class="admin-error">{{ authError }}</p>
      <div class="admin-layout">
        <nav class="admin-side" aria-label="后台功能">
          <span class="admin-side-group">数据治理</span>
          <button :class="{ on: tab === 'review' }" @click="openTab('review')">资料审核</button>
          <button :class="{ on: tab === 'changes' }" @click="openTab('changes')">变更审批</button>
          <button :class="{ on: tab === 'feedback' }" @click="openTab('feedback')">乘客纠错</button>
          <span class="admin-side-group">内容与来源</span>
          <button :class="{ on: tab === 'routes' }" @click="openTab('routes')">路线与照片</button>
          <button :class="{ on: tab === 'sources' }" @click="openTab('sources')">数据来源</button>
          <span class="admin-side-group">系统</span>
          <button :class="{ on: tab === 'accounts' }" @click="openTab('accounts')">账号与日志</button>
        </nav>
        <div class="admin-main">

      <AdminReviewPanel v-if="tab === 'review'" />

      <div v-else-if="tab === 'changes'" class="admin-card">
        <h3>设施变更申请与审批</h3>
        <div class="inline-form">
          <input v-model="changeRequest.facilityId" placeholder="设施编号" />
          <select v-model="changeRequest.changeType">
            <option value="UPDATE_REQUEST">修改信息</option>
            <option value="DEACTIVATE_REQUEST">停用设施</option>
            <option value="REACTIVATE_REQUEST">恢复展示</option>
          </select>
          <input v-model="changeRequest.reason" placeholder="变更理由（必填）" />
          <button class="primary-button" @click="submitChangeRequest">提交申请</button>
        </div>
        <textarea v-if="changeRequest.changeType === 'UPDATE_REQUEST'" v-model="changeRequest.fields" rows="2"
          placeholder='修改内容 JSON，例如 {"operating_status":"CLOSED","location_desc":"站厅层A端"}' />
        <p class="muted">可修改字段：facility_name、facility_type、in_station、paid_area_status、floor_desc、exit_no、
          location_desc、has_mother_baby、male_facility_desc、female_facility_desc、mother_baby_location_desc、
          has_accessible_facility、accessible_location_desc、operating_status、open_time_desc、nav_target_note。</p>

        <div v-if="!changes.length" class="empty-state">当前没有待审批的变更申请。</div>
        <article v-for="item in changes" :key="String(item.id)" class="change-item">
          <div class="review-meta">
            <strong>{{ item.stationName }} · {{ item.facilityName }} · {{ item.changeType }}</strong>
            <span>申请人 {{ item.applicant || '—' }}</span>
          </div>
          <p class="muted">理由：{{ item.requestReason }}</p>
          <button class="ghost-button" @click="showDiff(Number(item.id))">查看前后对比</button>
          <div v-if="changeDetailCache[Number(item.id)]" class="diff-table">
            <table>
              <thead><tr><th>字段</th><th>当前</th><th>变更为</th></tr></thead>
              <tbody>
                <tr v-for="row in diffRows(Number(item.id))" :key="row.label">
                  <td>{{ row.label }}</td><td>{{ row.before ?? '未设置' }}</td><td>{{ row.after ?? '清空' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="inline-form">
            <input v-model="approveNote[Number(item.id)]" placeholder="审批意见；驳回时必填" />
            <button class="primary-button" @click="submitApprove(Number(item.id))">同意并生效</button>
            <button class="secondary-button" @click="submitReject(Number(item.id))">驳回</button>
          </div>
        </article>
      </div>

      <div v-else-if="tab === 'routes'" class="admin-card">
        <h3>站内路线与照片</h3>
        <div class="inline-form">
          <select v-model="facilityId" @change="loadRoutes">
            <option value="">选择要维护的设施</option>
            <option v-for="item in facilities" :key="String(item.id)" :value="String(item.id)">
              {{ item.stationName }} · {{ item.facilityName }}（{{ item.status }} · #{{ item.id }}）
            </option>
          </select>
          <button class="secondary-button" @click="loadRoutes">刷新</button>
        </div>
        <p v-if="listFacilityError" class="admin-error">{{ listFacilityError }}</p>
        <p v-if="!facilities.length" class="muted">库里还没有设施记录。先在“资料审核”建档，或用实地调查表导入草稿。</p>

        <div v-if="facilityId" class="sub-form">
          <h4>新建路线草稿</h4>
          <div class="inline-form">
            <input v-model="routeForm.routeName" placeholder="路线名称，例如 B出入口→站厅厕所" />
            <input v-model="routeForm.startPointDesc" placeholder="起点说明，例如 昌岗站B出入口进闸后" />
            <select v-model="routeForm.routeType"><option value="IN_STATION">站内</option><option value="TO_STATION">到站</option></select>
            <button class="primary-button" @click="submitRoute">创建路线</button>
          </div>
        </div>

        <article v-for="route in routes" :key="String(route.id)" class="route-admin">
          <div class="review-meta">
            <strong>{{ route.routeName }} <span class="route-tag">路线 #{{ route.id }}</span></strong>
            <span>{{ route.routeStatus }}</span>
          </div>
          <p class="muted">起点：{{ route.startPointDesc }}<span v-if="route.endPointDesc"> · 终点：{{ route.endPointDesc }}</span></p>
          <ol>
            <li v-for="step in (route.steps as Array<Record<string, unknown>>)" :key="String(step.id)">
              {{ step.instruction }}
              <em v-if="step.mediaAssetId">（照片 {{ step.assetCode }} · 隐私 {{ step.privacyStatus }}）</em>
              <em v-else>（无照片，仅文字指引）</em>
            </li>
          </ol>
          <div class="inline-form">
            <input v-model="stepForm.instruction" placeholder="步骤说明（必填）" />
            <select v-model="stepForm.direction">
              <option value="STRAIGHT">直行</option><option value="LEFT">左转</option><option value="RIGHT">右转</option>
              <option value="UP">上楼</option><option value="DOWN">下楼</option><option value="ARRIVE">到达</option>
            </select>
            <input v-model="stepForm.landmark" placeholder="关键地标（可空）" />
            <input v-model="stepForm.floorDesc" placeholder="楼层（可空）" />
            <select v-model="stepForm.mediaAssetId">
              <option value="">不关联照片</option>
              <option v-for="photo in photos" :key="String(photo.id)" :value="String(photo.id)">
                {{ photo.assetCode }}（{{ photo.privacyStatus }}）
              </option>
            </select>
            <button class="primary-button" @click="submitStep(Number(route.id))">新增步骤</button>
          </div>
          <div class="inline-form">
            <button class="secondary-button" @click="submitPublishRoute(Number(route.id), route.routeStatus === 'PUBLISHED')">
              {{ route.routeStatus === 'PUBLISHED' ? '撤回为草稿' : '发布路线' }}
            </button>
            <span class="muted">至少 2 步，且不能有未通过隐私审核的照片</span>
          </div>
        </article>

        <div v-if="facilityId" class="sub-form">
          <h4>上传现场照片</h4>
          <div class="inline-form">
            <select v-model="photoTarget.routeId">
              <option value="">暂不关联路线</option>
              <option v-for="route in routes" :key="String(route.id)" :value="String(route.id)">路线 #{{ route.id }} {{ route.routeName }}</option>
            </select>
            <input type="file" accept="image/jpeg,image/png" @change="pickPhoto" />
            <button class="primary-button" :disabled="!photoFile" @click="submitPhoto">上传（自动清理 EXIF）</button>
          </div>
          <p class="muted">上传后默认不对外显示，需通过下面的隐私审核才会在乘客端出现。</p>
        </div>

        <div v-if="photos.length" class="diff-table">
          <table>
            <thead><tr><th>预览</th><th>编号</th><th>类型</th><th>EXIF</th><th>隐私状态</th><th>处理</th></tr></thead>
            <tbody>
              <tr v-for="photo in photos" :key="String(photo.id)">
                <td><img class="thumb" :src="previewUrl(Number(photo.id))" :alt="String(photo.assetCode)" @click="previewPhoto = previewUrl(Number(photo.id))" /></td>
                <td>{{ photo.assetCode }}</td>
                <td>{{ photo.mediaType }}</td>
                <td>{{ photo.exifRemoved ? '已清理' : '未清理' }}</td>
                <td>{{ photo.privacyStatus }}</td>
                <td>
                  <input v-model="privacyNote[Number(photo.id)]" placeholder="处理说明" />
                  <button class="ghost-button" @click="submitPrivacy(Number(photo.id), 'APPROVED')">通过</button>
                  <button class="ghost-button" @click="submitPrivacy(Number(photo.id), 'REJECTED')">驳回</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-else-if="tab === 'sources'" class="admin-card">
        <h3>数据来源与许可</h3>
        <div class="diff-table">
          <table>
            <thead><tr><th>来源</th><th>许可状态</th><th>展示</th><th>再分发</th><th>自动采集</th><th>启用</th><th>核验人</th></tr></thead>
            <tbody>
              <tr v-for="item in sources" :key="String(item.id)" :class="{ picked: sourceDraft.sourceId === String(item.id) }" @click="selectSource(item)">
                <td>{{ item.sourceName }}</td>
                <td>{{ item.permissionStatus }}</td>
                <td>{{ item.displayAllowed }}</td>
                <td>{{ item.redistributionAllowed }}</td>
                <td>{{ item.autoCollectAllowed }}</td>
                <td>{{ item.enabled ? '是' : '否' }}</td>
                <td>{{ item.licenseReviewedBy || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="muted">点击表格行选中来源编号后修改。当前选中：{{ sourceDraft.sourceId || '未选择' }}</p>
        <div class="review-form-grid">
          <label class="admin-field"><span>许可核验状态</span>
            <select v-model="sourceDraft.permissionStatus">
              <option value="">不修改</option><option value="APPROVED">APPROVED</option>
              <option value="PENDING_REVIEW">PENDING_REVIEW</option><option value="REJECTED">REJECTED</option>
              <option value="RESTRICTED">RESTRICTED</option>
            </select>
          </label>
          <label class="admin-field"><span>是否允许展示</span>
            <select v-model="sourceDraft.displayAllowed">
              <option value="">不修改</option><option value="ALLOWED">ALLOWED</option>
              <option value="NOT_ALLOWED">NOT_ALLOWED</option><option value="UNKNOWN">UNKNOWN</option>
              <option value="LOCAL_REFERENCE_PREVIEW">LOCAL_REFERENCE_PREVIEW</option>
              <option value="NOT_FOR_REDISTRIBUTION">NOT_FOR_REDISTRIBUTION</option>
            </select>
          </label>
          <label class="admin-field"><span>是否允许再分发</span>
            <select v-model="sourceDraft.redistributionAllowed">
              <option value="">不修改</option><option value="ALLOWED">ALLOWED</option>
              <option value="NOT_ALLOWED">NOT_ALLOWED</option><option value="UNKNOWN">UNKNOWN</option>
            </select>
          </label>
          <label class="admin-field"><span>是否允许自动采集</span>
            <select v-model="sourceDraft.autoCollectAllowed">
              <option value="">不修改</option><option value="NOT_ALLOWED">NOT_ALLOWED</option>
              <option value="ALLOWED">ALLOWED</option><option value="UNKNOWN">UNKNOWN</option>
            </select>
          </label>
          <label class="admin-field"><span>是否启用采集</span>
            <select v-model="sourceDraft.enabled">
              <option value="">不修改</option><option value="true">启用</option><option value="false">停用</option>
            </select>
          </label>
          <label class="admin-field full-width"><span>署名要求</span><input v-model="sourceDraft.attributionRequirement" /></label>
          <label class="admin-field full-width"><span>核验依据（网址/文件名/日期）</span><input v-model="sourceDraft.licenseReviewEvidence" /></label>
          <label class="admin-field full-width"><span>备注</span><input v-model="sourceDraft.notes" /></label>
        </div>
        <div class="inline-form">
          <button class="primary-button" @click="submitSource">保存修改</button>
          <button class="secondary-button" @click="submitSourceReview">只记录一次许可核验</button>
        </div>
      </div>

      <div v-else-if="tab === 'feedback'" class="admin-card">
        <h3>乘客纠错待处理</h3>
        <div v-if="!feedback.length" class="empty-state">没有待处理反馈。</div>
        <article v-for="item in feedback" :key="String(item.id)" class="change-item">
          <div class="review-meta">
            <strong>{{ item.stationName || '—' }} · {{ item.feedbackType }}</strong>
            <span>{{ item.createdAt }}</span>
          </div>
          <p>{{ item.content }}</p>
          <p v-if="item.contact" class="muted">回访方式：{{ item.contact }}（仅后台可见）</p>
          <div class="inline-form">
            <select v-model="decisionFor(Number(item.id)).decision">
              <option value="ACCEPTED">采纳并安排修改</option>
              <option value="NEED_FIELD_SURVEY">需现场核实</option>
              <option value="REJECTED">不予采纳</option>
              <option value="DUPLICATED">重复反馈</option>
            </select>
            <input v-model="decisionFor(Number(item.id)).note" placeholder="处理说明（必填）" />
            <button class="primary-button" @click="submitFeedbackDecision(Number(item.id))">保存处理结论</button>
          </div>
        </article>
      </div>

      <div v-else-if="tab === 'accounts'" class="admin-card">
        <h3>管理员账号</h3>
        <div class="review-form-grid">
          <label class="admin-field"><span>登录名</span><input v-model="accountForm.username" /></label>
          <label class="admin-field"><span>姓名</span><input v-model="accountForm.displayName" /></label>
          <label class="admin-field"><span>角色</span>
            <select v-model="accountForm.roleCode">
              <option v-for="role in roles" :key="role.code" :value="role.code">{{ role.label }}</option>
            </select>
          </label>
          <label class="admin-field"><span>初始口令</span><input v-model="accountForm.password" type="password" /></label>
        </div>
        <div v-if="roles.length" class="role-notes">
          <p v-for="role in roles" :key="role.code"><strong>{{ role.label }}</strong>：{{ role.permissions.join('、') }}</p>
        </div>
        <button class="primary-button" @click="submitAccount">创建账号</button>
        <div class="diff-table">
          <table>
            <thead><tr><th>登录名</th><th>姓名</th><th>角色</th><th>状态</th><th>最近登录</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="item in accounts" :key="String(item.id)">
                <td>{{ item.username }}</td><td>{{ item.displayName }}</td><td>{{ item.roleLabel }}</td>
                <td>{{ item.status }}</td><td>{{ item.lastLoginAt || '从未登录' }}</td>
                <td>
                  <button class="ghost-button" @click="toggleAccount(item)">{{ item.status === 'ACTIVE' ? '停用' : '启用' }}</button>
                  <button class="ghost-button" @click="submitReset(item)">重置口令</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <h3>操作日志</h3>
        <div class="inline-form">
          <input v-model="auditFilter.username" placeholder="按操作人筛选" />
          <select v-model="auditFilter.action">
            <option value="">全部动作</option>
            <option v-for="a in auditActions" :key="a" :value="a">{{ a }}</option>
          </select>
          <button class="secondary-button" @click="loadAuditLogs">查询</button>
          <span class="muted">共 {{ auditTotal }} 条，显示最近 {{ auditLogs.length }} 条</span>
        </div>
        <div class="diff-table">
          <table>
            <thead><tr><th>时间</th><th>操作人</th><th>动作</th><th>对象</th><th>结果</th><th>说明</th></tr></thead>
            <tbody>
              <tr v-for="item in auditLogs" :key="String(item.id)">
                <td>{{ item.createdAt }}</td><td>{{ item.username }}</td><td>{{ item.action }}</td>
                <td>{{ item.targetType }} {{ item.targetId }}</td><td>{{ item.result }}</td><td>{{ item.detail }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
      </div>
      </div>

      <div v-if="previewPhoto" class="photo-mask" @click="previewPhoto = ''">
      <img :src="previewPhoto" alt="现场照片大图" />
      <span>点击任意位置关闭 · 该预览仅登录后台可见，未通过隐私审核不会出现在乘客端</span>
    </div>
    </template>
  </section>
</template>
