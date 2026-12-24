<script setup lang="ts">
import axios from 'axios'
import { computed, reactive, ref } from 'vue'
import {
  adminLogin,
  adminLogout,
  decideReviewFragment,
  describeError,
  getDraftFacilities,
  getReviewFragments,
  changeAdminPassword,
  publishDraftFacility,
  splitReviewFragment,
  type AdminSession,
  type DraftFacility,
  type ReviewFragment,
  approveToiletMedia,
  importCommonsImage,
  listToiletMedia,
  searchCommonsImages,
  type CommonsImageItem,
  saveStationCoordinates,
  uploadToiletMedia,
  type ToiletMediaItem,
} from '../services/adminReviewApi'
import { getStations } from '../services/api'
import { resolveStationCoordinates, type CoordFailure, type ResolvedCoordinate } from '../services/amapBrowser'

type FragmentForm = {
  facilityType: string
  facilityName: string
  locationDesc: string
  reviewer: string
  note: string
  splitText: string
}

const SESSION_KEY = 'metro2-admin-token'
const token = ref(window.sessionStorage.getItem(SESSION_KEY) || '')
const username = ref('')
const password = ref('')
const reviewer = ref('管理员')
const fragments = ref<ReviewFragment[]>([])
const drafts = ref<DraftFacility[]>([])
const total = ref(0)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const forms = reactive<Record<number, FragmentForm>>({})
const geoRunning = ref(false)
const geoProgress = ref('')
const geoItems = ref<ResolvedCoordinate[]>([])
const geoFailed = ref<CoordFailure[]>([])
const hasToken = computed(() => token.value.trim().length > 0)

async function collectCoordinates() {
  geoRunning.value = true
  error.value = ''
  notice.value = ''
  geoItems.value = []
  geoFailed.value = []
  geoProgress.value = '正在加载高德 JS API……'
  try {
    const list = await getStations()
    const result = await resolveStationCoordinates(list, (done, total, current) => {
      geoProgress.value = '已解析 ' + done + '/' + total + (current ? ' · ' + current : '')
    })
    geoItems.value = result.items
    geoFailed.value = result.failed
    geoProgress.value = '解析完成：命中 ' + result.items.length + ' 站，未命中 ' + result.failed.length + ' 站。核对无误后点「写入数据库」。'
  } catch (cause) {
    error.value = describeError(cause, '浏览器端解析失败，请确认高德 JS API Key 与安全密钥可用。')
  } finally {
    geoRunning.value = false
  }
}

async function pushCoordinates() {
  if (!geoItems.value.length) return
  geoRunning.value = true
  error.value = ''
  try {
    const result = await saveStationCoordinates(token.value.trim(), {
      provider: '高德JS API（浏览器端）',
      items: geoItems.value.map((item) => ({ stationId: item.stationId, longitude: item.longitude, latitude: item.latitude })),
    })
    geoProgress.value = '已写入 ' + result.stored + ' 个站点坐标（GCJ02，状态 GEOCODED_UNVERIFIED）。回乘客查询刷新即可看到线路与站点。'
    if (result.rejected.length) error.value = '被拒绝的条目：' + result.rejected.join('；')
  } catch (cause) {
    error.value = describeError(cause, '坐标入库失败，请确认已登录且令牌有效。')
  } finally {
    geoRunning.value = false
  }
}

const pwOld = ref('')
const pwNew = ref('')
const pwConfirm = ref('')
const pwBusy = ref(false)
const pwError = ref('')

function resetPasswordForm() {
  pwOld.value = ''
  pwNew.value = ''
  pwConfirm.value = ''
  pwError.value = ''
}

async function submitPassword() {
  pwError.value = ''
  notice.value = ''
  if (pwNew.value !== pwConfirm.value) {
    pwError.value = '两次输入的新密码不一致。'
    return
  }
  pwBusy.value = true
  try {
    await changeAdminPassword(token.value.trim(), pwOld.value, pwNew.value)
    resetPasswordForm()
    token.value = ''
    window.sessionStorage.removeItem(SESSION_KEY)
    fragments.value = []
    drafts.value = []
    notice.value = '密码已更新（数据库仅存 BCrypt 哈希）。旧令牌已失效，请用新密码重新登录。'
  } catch (cause) {
    pwError.value = describeError(cause, '修改失败，请确认原密码正确。')
  } finally {
    pwBusy.value = false
  }
}

const mediaTarget = ref('')
const mediaCaption = ref('')
const mediaSource = ref('')
const mediaFile = ref<File | null>(null)
const mediaBusy = ref(false)
const mediaMessage = ref('')
const mediaItems = ref<ToiletMediaItem[]>([])
const commonsKeyword = ref('')
const commonsItems = ref<CommonsImageItem[]>([])
const commonsBusy = ref(false)
const commonsMessage = ref('')

function onMediaPick(event: Event) {
  const input = event.target as HTMLInputElement
  mediaFile.value = input.files && input.files.length ? input.files[0] : null
}

async function searchCommons() {
  const keyword = commonsKeyword.value.trim() || mediaTarget.value.trim()
  if (!keyword) {
    commonsMessage.value = '请先填写检索词或 targetKey。'
    return
  }
  commonsBusy.value = true
  commonsMessage.value = '正在检索 Wikimedia Commons…'
  try {
    commonsItems.value = await searchCommonsImages(token.value.trim(), keyword)
    commonsMessage.value = '取到 ' + commonsItems.value.length + ' 个结果，仅自由许可可导入。'
  } catch (cause) {
    commonsItems.value = []
    commonsMessage.value = describeError(cause, '检索失败。')
  } finally {
    commonsBusy.value = false
  }
}

async function importCommons(item: CommonsImageItem) {
  commonsBusy.value = true
  try {
    const result = await importCommonsImage(token.value.trim(), {
      targetKey: mediaTarget.value.trim(),
      title: item.title,
      caption: item.artist,
    })
    commonsMessage.value = '已导入 assetId=' + result.assetId + '（' + result.license + '）。'
    await loadMedia()
  } catch (cause) {
    commonsMessage.value = describeError(cause, '导入失败。')
  } finally {
    commonsBusy.value = false
  }
}

async function uploadMedia() {
  if (!mediaFile.value || !mediaTarget.value.trim()) return
  mediaBusy.value = true
  mediaMessage.value = ''
  try {
    const result = await uploadToiletMedia(token.value.trim(), mediaTarget.value.trim(), mediaFile.value, mediaCaption.value.trim(), mediaSource.value.trim())
    mediaMessage.value = result.message + '（assetId=' + result.assetId + '）'
    mediaFile.value = null
    const picker = document.querySelector('input[type=file]') as HTMLInputElement | null
    if (picker) picker.value = ''
    await loadMedia()
  } catch (cause) {
    mediaMessage.value = describeError(cause, '上传失败。')
  } finally {
    mediaBusy.value = false
  }
}

async function loadMedia() {
  mediaBusy.value = true
  try {
    mediaItems.value = await listToiletMedia(token.value.trim(), mediaTarget.value.trim())
    mediaMessage.value = '该对象下共 ' + mediaItems.value.length + ' 张照片。'
  } catch (cause) {
    mediaMessage.value = describeError(cause, '读取失败。')
  } finally {
    mediaBusy.value = false
  }
}

async function approveMedia(assetId: number) {
  mediaBusy.value = true
  try {
    await approveToiletMedia(token.value.trim(), assetId, reviewer.value || 'admin')
    mediaMessage.value = '已通过审核，乘客端现在可以看到这张照片。'
    await loadMedia()
  } catch (cause) {
    mediaMessage.value = describeError(cause, '审核操作失败。')
  } finally {
    mediaBusy.value = false
  }
}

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

async function login() {
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    const session: AdminSession = await adminLogin(username.value.trim(), password.value)
    token.value = session.token
    window.sessionStorage.setItem(SESSION_KEY, session.token)
    password.value = ''
    if (reviewer.value === '管理员') reviewer.value = session.displayName || session.username
    await loadData()
  } catch (cause) {
    error.value = describeError(cause, '登录失败，请确认账号和密码。')
    token.value = ''
    window.sessionStorage.removeItem(SESSION_KEY)
  } finally {
    busy.value = false
  }
}

async function logout() {
  const current = token.value.trim()
  token.value = ''
  window.sessionStorage.removeItem(SESSION_KEY)
  fragments.value = []
  drafts.value = []
  total.value = 0
  notice.value = '已退出登录。'
  if (current) await adminLogout(current)
}

async function loadData() {
  if (!hasToken.value) {
    error.value = '请先使用管理员账号登录。'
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
    error.value = describeError(cause, '读取审核数据失败，请检查登录状态和后端服务。')
    if (axios.isAxiosError(cause) && cause.response?.status === 401) {
      token.value = ''
      window.sessionStorage.removeItem(SESSION_KEY)
    }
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
      <template v-if="!hasToken">
        <label class="admin-field">
          <span>管理员账号</span>
          <input v-model="username" autocomplete="username" placeholder="admin" />
        </label>
        <label class="admin-field">
          <span>登录密码</span>
          <input v-model="password" type="password" autocomplete="current-password" @keyup.enter="login" />
        </label>
        <button class="primary-button" :disabled="busy || !username.trim() || !password" @click="login">
          {{ busy ? '登录中…' : '登录审核中心' }}
        </button>
        <p class="admin-hint">账号密码由后端 admin_user 表校验，密码只以 BCrypt 哈希保存；令牌仅保留在当前浏览器标签页。</p>
      </template>
      <template v-else>
        <div class="admin-session-line">
          <span class="admin-session-badge">已登录</span>
          <strong>{{ username || 'admin' }}</strong>
        </div>
        <label class="admin-field">
          <span>审核人</span>
          <input v-model="reviewer" autocomplete="name" />
        </label>
        <div class="admin-actions">
          <button class="primary-button" :disabled="busy" @click="loadData">{{ busy ? '处理中…' : '刷新待审核数据' }}</button>
          <button class="secondary-button" :disabled="busy" @click="logout">退出登录</button>
        </div>
      </template>
      <p v-if="error" class="admin-error">{{ error }}</p>
      <p v-if="notice" class="admin-notice">{{ notice }}</p>
    </section>

    <section v-if="hasToken" class="admin-card">
      <div class="admin-section-title">
        <div><h2>站点坐标采集（浏览器端高德 JS API）</h2><p>用现有 JS Key 逐个解析 24 站，确认后再写入数据库</p></div>
      </div>
      <div class="admin-actions">
        <button class="secondary-button" :disabled="geoRunning" @click="collectCoordinates">{{ geoRunning ? '解析中…' : '开始解析 24 站' }}</button>
        <button class="primary-button" :disabled="geoRunning || !geoItems.length" @click="pushCoordinates">写入数据库</button>
      </div>
      <p v-if="geoProgress" class="admin-notice">{{ geoProgress }}</p>
      <div v-if="geoFailed.length" class="admin-hint">未命中：{{ geoFailed.map((item) => item.stationName).join('、') }}</div>
      <div v-if="geoItems.length" class="geo-preview">
        <span v-for="item in geoItems" :key="item.stationId">
          {{ item.stationName }} · {{ item.longitude.toFixed(5) }},{{ item.latitude.toFixed(5) }} · {{ item.matchedName }}
        </span>
      </div>
    </section>

    <section v-if="hasToken" class="admin-card">
      <div class="admin-section-title">
        <div><h2>厕所现场照片</h2><p>只接受自行拍摄或已获授权的图片；审核通过后乘客端才可见</p></div>
      </div>
      <label class="admin-field">
        <span>关联对象 targetKey</span>
        <input v-model="mediaTarget" placeholder="CANDIDATE:GZ2-019-C01 或 FACILITY:12" />
      </label>
      <label class="admin-field">
        <span>照片说明（可选）</span>
        <input v-model="mediaCaption" placeholder="例如：C出口通道进来左转 20 米" />
      </label>
      <label class="admin-field">
        <span>来源与授权说明</span>
        <input v-model="mediaSource" placeholder="例如：2026-12-24 本站自拍，可用于本项目" />
      </label>
      <label class="admin-field">
        <span>选择图片（JPEG / PNG / WebP，8MB 以内）</span>
        <input type="file" accept="image/jpeg,image/png,image/webp" @change="onMediaPick" />
      </label>
      <div class="admin-actions">
        <button class="primary-button" :disabled="mediaBusy || !mediaFile || !mediaTarget.trim()" @click="uploadMedia">
          {{ mediaBusy ? '处理中…' : '上传照片' }}
        </button>
        <button class="secondary-button" :disabled="mediaBusy || !mediaTarget.trim()" @click="loadMedia">查看已有照片</button>
      </div>
      <div class="admin-section-title" style="margin-top:14px">
        <div><h3>从 Wikimedia Commons 抓取</h3><p>只导入自由许可图片，自动写入作者与授权署名</p></div>
      </div>
      <label class="admin-field">
        <span>检索词（关键词，或 Category:分类名）</span>
        <input v-model="commonsKeyword" placeholder="Category:Guangzhou South Railway Station" @keyup.enter="searchCommons" />
      </label>
      <div class="admin-actions">
        <button class="secondary-button" :disabled="commonsBusy" @click="searchCommons">检索图片</button>
      </div>
      <p v-if="commonsMessage" class="admin-notice">{{ commonsMessage }}</p>
      <div v-if="commonsItems.length" class="commons-grid">
        <div v-for="item in commonsItems" :key="item.title" class="commons-item">
          <img :src="item.thumbUrl" :alt="item.title" loading="lazy" referrerpolicy="no-referrer" />
          <p class="commons-meta">{{ item.license }} · {{ item.width }}×{{ item.height }}</p>
          <button class="secondary-button" :disabled="!item.licenseFree || commonsBusy || !mediaTarget.trim()" @click="importCommons(item)">
            导入
          </button>
        </div>
      </div>

      <p v-if="mediaMessage" class="admin-notice">{{ mediaMessage }}</p>
      <div v-if="mediaItems.length" class="media-admin">
        <div v-for="shot in mediaItems" :key="shot.assetId" class="media-admin-item">
          <img :src="shot.url" :alt="shot.caption || shot.assetCode" />
          <div><strong>{{ shot.assetCode }}</strong><p>{{ shot.caption || '无说明' }} · {{ shot.reviewStatus }}</p></div>
          <button class="secondary-button" :disabled="mediaBusy || shot.reviewStatus === 'APPROVED'" @click="approveMedia(shot.assetId)">审核通过</button>
        </div>
      </div>
    </section>


    <section v-if="hasToken" class="admin-card">
      <div class="admin-section-title">
        <div><h2>修改登录密码</h2><p>校验原密码，新密码以 BCrypt 重存；改完后旧令牌立即失效</p></div>
      </div>
      <label class="admin-field">
        <span>原密码</span>
        <input v-model="pwOld" type="password" autocomplete="current-password" />
      </label>
      <label class="admin-field">
        <span>新密码（至少 6 位，建议字母加数字）</span>
        <input v-model="pwNew" type="password" autocomplete="new-password" />
      </label>
      <label class="admin-field">
        <span>确认新密码</span>
        <input v-model="pwConfirm" type="password" autocomplete="new-password" @keyup.enter="submitPassword" />
      </label>
      <div class="admin-actions">
        <button class="primary-button" :disabled="pwBusy || !pwOld || !pwNew" @click="submitPassword">
          {{ pwBusy ? '提交中…' : '确认修改密码' }}
        </button>
        <button class="secondary-button" :disabled="pwBusy" @click="resetPasswordForm">清空</button>
      </div>
      <p v-if="pwError" class="admin-error">{{ pwError }}</p>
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
