import axios from 'axios'
import type { AdminProfile, PagedResult, ReviewFragment } from '../types'

const http = axios.create({ baseURL: '/api/v1', timeout: 20000, withCredentials: true })

let csrfToken = ''

export function setCsrfToken(token: string) {
  csrfToken = token
}

export function getCsrfToken() {
  return csrfToken
}

function csrfHeaders() {
  return csrfToken ? { 'X-CSRF-Token': csrfToken } : {}
}

export async function login(username: string, password: string): Promise<AdminProfile> {
  const response = await http.post<AdminProfile>('/admin/auth/login', { username, password })
  setCsrfToken(response.data.csrfToken ?? '')
  return response.data
}

export async function logout() {
  const response = await http.post('/admin/auth/logout', {}, { headers: csrfHeaders() })
  setCsrfToken('')
  return response.data
}

export async function currentProfile(): Promise<AdminProfile> {
  const response = await http.get<AdminProfile>('/admin/auth/me')
  return response.data
}

export async function changePassword(currentPassword: string, newPassword: string) {
  const response = await http.post('/admin/auth/password', { currentPassword, newPassword }, { headers: csrfHeaders() })
  setCsrfToken('')
  return response.data
}

export async function listRoles() {
  const response = await http.get('/admin/auth/roles')
  return response.data
}

export async function listAccounts() {
  const response = await http.get('/admin/accounts')
  return response.data
}

export async function createAccount(payload: { username: string; displayName: string; roleCode: string; password: string; forcePasswordChange?: boolean }) {
  const response = await http.post('/admin/accounts', payload, { headers: csrfHeaders() })
  return response.data
}

export async function updateAccount(accountId: number, payload: { status?: string; roleCode?: string; displayName?: string }) {
  const response = await http.patch('/admin/accounts/' + accountId, payload, { headers: csrfHeaders() })
  return response.data
}

export async function resetAccountPassword(accountId: number, password: string) {
  const response = await http.post('/admin/accounts/' + accountId + '/password-reset', { password }, { headers: csrfHeaders() })
  return response.data
}

export async function listFragments(status = 'PENDING_REVIEW', page = 0, size = 30): Promise<PagedResult<ReviewFragment>> {
  const response = await http.get<PagedResult<ReviewFragment>>('/admin/review/fragments', { params: { status, page, size } })
  return response.data
}

export async function decideFragment(fragmentId: number, payload: Record<string, unknown>) {
  const response = await http.post('/admin/review/fragments/' + fragmentId + '/decision', payload, { headers: csrfHeaders() })
  return response.data
}

export async function splitFragment(fragmentId: number, parts: string[], note: string) {
  const response = await http.post('/admin/review/fragments/' + fragmentId + '/split', { parts, note }, { headers: csrfHeaders() })
  return response.data
}

export async function listDraftFacilities() {
  const response = await http.get('/admin/review/facilities')
  return response.data
}

export async function publishFacility(facilityId: number, verificationNote: string) {
  const response = await http.post('/admin/review/facilities/' + facilityId + '/publish',
    { verificationNote, confirmedCurrent: true }, { headers: csrfHeaders() })
  return response.data
}

export async function listFacilities(params: { status?: string; stationId?: number; page?: number; size?: number }) {
  const response = await http.get('/admin/facilities', { params })
  return response.data
}

export async function facilityDetail(facilityId: number) {
  const response = await http.get('/admin/facilities/' + facilityId)
  return response.data
}

export async function createChangeRequest(facilityId: number, payload: { changeType: string; proposal?: Record<string, unknown>; reason: string }) {
  const response = await http.post('/admin/facilities/' + facilityId + '/change-requests', payload, { headers: csrfHeaders() })
  return response.data
}

export async function listChanges(status = 'PENDING') {
  const response = await http.get('/admin/facility-changes', { params: { status } })
  return response.data
}

export async function changeDetail(changeId: number) {
  const response = await http.get('/admin/facility-changes/' + changeId)
  return response.data
}

export async function approveChange(changeId: number, note: string) {
  const response = await http.post('/admin/facility-changes/' + changeId + '/approve', { note }, { headers: csrfHeaders() })
  return response.data
}

export async function rejectChange(changeId: number, note: string) {
  const response = await http.post('/admin/facility-changes/' + changeId + '/reject', { note }, { headers: csrfHeaders() })
  return response.data
}

export async function listDataSources() {
  const response = await http.get('/admin/data-sources')
  return response.data
}

export async function updateDataSource(sourceId: number, payload: Record<string, unknown>) {
  const response = await http.put('/admin/data-sources/' + sourceId, payload, { headers: csrfHeaders() })
  return response.data
}

export async function reviewDataSource(sourceId: number, evidence: string) {
  const response = await http.post('/admin/data-sources/' + sourceId + '/license-review', { evidence }, { headers: csrfHeaders() })
  return response.data
}

export async function listAdminCandidates(stationId: number) {
  const response = await http.get('/admin/stations/' + stationId + '/facility-candidates', { params: { includeRestricted: true } })
  return response.data
}

export async function listRoutes(facilityId: number) {
  const response = await http.get('/admin/facilities/' + facilityId + '/routes')
  return response.data
}

export async function createRoute(facilityId: number, payload: Record<string, unknown>) {
  const response = await http.post('/admin/facilities/' + facilityId + '/routes', payload, { headers: csrfHeaders() })
  return response.data
}

export async function addStep(routeId: number, payload: Record<string, unknown>) {
  const response = await http.post('/admin/routes/' + routeId + '/steps', payload, { headers: csrfHeaders() })
  return response.data
}

export async function publishRoute(routeId: number) {
  const response = await http.post('/admin/routes/' + routeId + '/publish', {}, { headers: csrfHeaders() })
  return response.data
}

export async function unpublishRoute(routeId: number) {
  const response = await http.post('/admin/routes/' + routeId + '/unpublish', {}, { headers: csrfHeaders() })
  return response.data
}

export async function uploadPhoto(file: File, meta: { stationId?: number; facilityId?: number; routeId?: number; sourceNote?: string }) {
  const form = new FormData()
  form.append('file', file)
  Object.entries(meta).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') form.append(key, String(value))
  })
  const response = await http.post('/admin/photo-assets', form, { headers: { ...csrfHeaders(), 'Content-Type': 'multipart/form-data' }, timeout: 60000 })
  return response.data
}

export async function listPhotos(params: { facilityId?: number; status?: string }) {
  const response = await http.get('/admin/photo-assets', { params })
  return response.data
}

export async function reviewPhoto(assetId: number, decision: string, note: string) {
  const response = await http.post('/admin/photo-assets/' + assetId + '/privacy-review', { decision, note }, { headers: csrfHeaders() })
  return response.data
}

export async function listFeedback(status = 'PENDING') {
  const response = await http.get('/admin/feedback', { params: { status } })
  return response.data
}

export async function decideFeedback(feedbackId: number, decision: string, note: string) {
  const response = await http.post('/admin/feedback/' + feedbackId + '/decision', { decision, note }, { headers: csrfHeaders() })
  return response.data
}

export async function listAuditLogs(params: { username?: string; action?: string; page?: number; size?: number }) {
  const response = await http.get('/admin/audit-logs', { params })
  return response.data
}

export function adminErrorMessage(error: unknown, fallback = '操作失败，请查看后台日志'): string {
  const data = (error as { response?: { data?: { message?: string } } })?.response?.data
  if (data?.message) return data.message
  return fallback
}

export default http
