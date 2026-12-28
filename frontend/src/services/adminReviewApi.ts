import axios from 'axios'

const http = axios.create({ baseURL: '/api/v1', timeout: 15000, withCredentials: true })

let csrfToken = ''
export function setReviewCsrfToken(token: string) { csrfToken = token }
http.interceptors.request.use((config) => {
  if (csrfToken) config.headers['X-CSRF-Token'] = csrfToken
  return config
})
http.interceptors.response.use((response) => {
  const data = response.data as unknown as Record<string, unknown> | undefined
  if (data && typeof data.csrfToken === 'string' && data.csrfToken) setReviewCsrfToken(data.csrfToken)
  return response
})



function adminConfig() {
  return { headers: {} }
}

export interface AdminSession {
  token: string
  username: string
  displayName: string
  role: string
  expiresInSeconds: number
}

export function describeError(cause: unknown, fallback: string) {
  if (axios.isAxiosError(cause)) {
    const message = (cause.response?.data as { message?: string } | undefined)?.message
    if (message) return message
    if (cause.response?.status === 401) return '登录状态已失效，请重新登录。'
  }
  return cause instanceof Error ? cause.message : fallback
}

export async function adminLogin(username: string, password: string): Promise<AdminSession> {
  const response = await http.post<AdminSession>('/admin/auth/login', { username, password })
  const data = response.data as unknown as Record<string, unknown>
  if (typeof data.csrfToken === 'string' && data.csrfToken) setReviewCsrfToken(data.csrfToken)
  return { ...response.data, token: 'cookie-session' } as AdminSession
}

export async function adminLogout() {
  try {
    await http.post('/admin/auth/logout', {}, adminConfig())
  } catch {
    /* 令牌由浏览器侧持有，后端报错不影响本地退出 */
  }
}

export interface ReviewFragment {
  id: number
  rawRecordId: number
  fragmentNo: number
  rawText: string
  proposedFacilityType: string
  reviewStatus: string
  reviewNote: string | null
  stationId: number | null
  stationCode: string | null
  stationName: string | null
  sourceName: string | null
  sourceUrl: string | null
  sourcePageIndex: string | null
  sourceDocumentDate: string | null
}

export interface DraftFacility {
  id: number
  facilityCode: string
  facilityName: string
  facilityType: string
  locationDesc: string
  verificationStatus: string
  stationName: string
}

export async function getReviewFragments(_token: string) {
  const response = await http.get<{ items: ReviewFragment[]; total: number; page: number; size: number }>(
    '/admin/review/fragments', adminConfig(),
  )
  return response.data
}

export async function decideReviewFragment(_token: string, fragmentId: number, payload: {
  action: 'CREATE_FACILITY' | 'EXCLUDE' | 'NEEDS_SPLIT'
  facilityType?: string
  facilityName?: string
  locationDesc?: string
  reviewer: string
  note?: string
}) {
  const response = await http.post(`/admin/review/fragments/${fragmentId}/decision`, payload, adminConfig())
  return response.data
}

export async function splitReviewFragment(_token: string, fragmentId: number, parts: string[], reviewer: string, note: string) {
  const response = await http.post(
    `/admin/review/fragments/${fragmentId}/split`, { parts, reviewer, note }, adminConfig(),
  )
  return response.data
}

export async function getDraftFacilities(_token: string) {
  const response = await http.get<DraftFacility[]>('/admin/review/facilities', adminConfig())
  return response.data
}

export async function publishDraftFacility(_token: string, facilityId: number, reviewer: string, verificationNote: string) {
  const response = await http.post(
    `/admin/review/facilities/${facilityId}/publish`,
    { reviewer, verificationNote, confirmedCurrent: true },
    adminConfig(),
  )
  return response.data
}

import type { StationGeoSummary, StationCoordSaveSummary } from '../types/nearby'

export async function geocodeStations(_token: string, apply: boolean): Promise<StationGeoSummary> {
  const response = await http.post<StationGeoSummary>('/admin/geo/stations', { apply }, adminConfig())
  return response.data
}

export interface StationCoordinatePayload {
  provider?: string
  items: { stationId: number; longitude: number; latitude: number }[]
}

export async function saveStationCoordinates(_token: string, payload: StationCoordinatePayload): Promise<StationCoordSaveSummary> {
  const response = await http.post<StationCoordSaveSummary>(
    '/admin/geo/stations/coordinates', payload, adminConfig(),
  )
  return response.data
}

export async function changeAdminPassword(
  _token: string, oldPassword: string, newPassword: string,
): Promise<{ changed: boolean; username: string; sessionsInvalidated: boolean }> {
  const response = await http.post(
    '/admin/auth/change-password',
    { oldPassword, newPassword },
    adminConfig(),
  )
  return response.data
}
export interface ToiletMediaItem {
  assetId: number
  assetCode: string
  caption: string | null
  reviewStatus: string
  sourceNote: string | null
  url: string
}

export async function uploadToiletMedia(_token: string, targetKey: string, file: File, caption: string, sourceNote: string) {
  const form = new FormData()
  form.append('targetKey', targetKey)
  form.append('file', file)
  if (caption) form.append('caption', caption)
  if (sourceNote) form.append('sourceNote', sourceNote)
  const response = await http.post('/admin/media', form, adminConfig())
  return response.data as { assetId: number; reviewStatus: string; message: string }
}

export async function listToiletMedia(_token: string, targetKey: string): Promise<ToiletMediaItem[]> {
  const response = await http.get<{ items: ToiletMediaItem[] }>('/admin/media', {
    params: { targetKey },
    ...adminConfig(),
  })
  return response.data.items
}

export async function approveToiletMedia(_token: string, assetId: number, reviewer: string) {
  const response = await http.post('/admin/media/' + assetId + '/approve', { reviewer }, adminConfig())
  return response.data
}

export interface CommonsImageItem {
  title: string
  thumbUrl: string
  pageUrl: string
  mime: string
  width: number
  height: number
  license: string
  artist: string
  licenseFree: boolean
}

export async function searchCommonsImages(_token: string, keyword: string): Promise<CommonsImageItem[]> {
  const response = await http.get<{ items: CommonsImageItem[] }>('/admin/images/search', {
    params: { q: keyword },
    ...adminConfig(),
  })
  return response.data.items
}

export async function importCommonsImage(
  _token: string,
  payload: { targetKey: string; title: string; caption?: string },
) {
  const response = await http.post('/admin/images/import', payload, adminConfig())
  return response.data as { assetId: number; license: string; message: string }
}
