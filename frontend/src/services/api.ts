import axios from 'axios'
import type { NearbyToilets } from '../types/nearby'
import type { CandidateAccess, Facility, FacilityDetail, FacilityReferenceCandidate, FacilityRoute,
  Station, StationDetail } from '../types'

const http = axios.create({ baseURL: '/api/v1', timeout: 12000, withCredentials: true })

export interface RequestHandle<T> {
  promise: Promise<T>
  cancel: () => void
}

/** 带取消的 GET：连续输入搜索时，旧请求不会覆盖新结果。 */
export function getCancelable<T>(url: string, params?: Record<string, unknown>): RequestHandle<T> {
  const controller = new AbortController()
  const promise = http.get<T>(url, { params, signal: controller.signal }).then((response) => response.data)
  return { promise, cancel: () => controller.abort() }
}

export async function getStations(keyword = ''): Promise<Station[]> {
  const response = await http.get<Station[]>('/stations', { params: keyword ? { q: keyword } : {} })
  return response.data
}

export async function getStationDetail(stationId: number): Promise<StationDetail> {
  const response = await http.get<StationDetail>('/stations/' + stationId)
  return response.data
}

export async function getStationFacilities(stationId: number): Promise<Facility[]> {
  const response = await http.get<Facility[]>('/stations/' + stationId + '/facilities')
  return response.data
}

export async function getStationFacilityCandidates(stationId: number): Promise<FacilityReferenceCandidate[]> {
  const response = await http.get<FacilityReferenceCandidate[]>('/stations/' + stationId + '/facility-candidates')
  return response.data
}

export async function getCandidateAccess(stationId: number): Promise<CandidateAccess> {
  const response = await http.get<CandidateAccess>('/stations/' + stationId + '/facility-candidates/access')
  return response.data
}

export async function getFacilityDetail(facilityId: number): Promise<FacilityDetail> {
  const response = await http.get<FacilityDetail>('/facilities/' + facilityId)
  return response.data
}

export async function getFacilityRoutes(facilityId: number): Promise<FacilityRoute[]> {
  const response = await http.get<FacilityRoute[]>('/facilities/' + facilityId + '/routes')
  return response.data
}

export async function getMapFacilities(): Promise<Facility[]> {
  const response = await http.get<Facility[]>('/facilities/map')
  return response.data
}

/** 周边厕所检索。半径由后端固定 500 米，前端不再传 radius，避免把业务边界做成可调参数。 */
export async function getNearbyToilets(stationId: number): Promise<NearbyToilets> {
  const response = await http.get<NearbyToilets>('/stations/' + stationId + '/nearby-toilets')
  return response.data
}

export interface GuidanceResult {
  guidance: string
  text?: string
  source?: string
  generatedBy?: string
  [key: string]: unknown
}

export async function requestGuidance(payload: Record<string, unknown>): Promise<GuidanceResult> {
  const response = await http.post('/ai/guidance', payload)
  return response.data
}

export interface FeedbackPayload {
  stationId?: number
  facilityId?: number
  feedbackType: string
  content: string
  contact?: string
  pageContext?: string
}

export async function submitFeedback(payload: FeedbackPayload) {
  const response = await http.post('/feedback', payload)
  return response.data as { feedbackId: number; message: string }
}

/** 区分“请求被取消”和“真的失败”，避免旧请求把页面切成错误态。 */
export function isCanceled(error: unknown): boolean {
  if (axios.isCancel(error)) return true
  if (error instanceof DOMException && error.name === 'AbortError') return true
  const code = (error as { code?: string })?.code
  return code === 'ERR_CANCELED' || code === 'ABORT_ERR'
}

export function errorMessage(error: unknown, fallback: string): string {
  const status = (error as { response?: { status?: number } })?.response?.status
  const reason = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  if (reason) return reason
  if (status === 429) return '操作太频繁，请稍后再试'
  if (status && status >= 500) return '服务暂时不可用，请稍后重试'
  return fallback
}

export default http

export interface AccessAddress {
  name: string
  ip: string
  hotspot: boolean
}

export async function getAccessAddresses(): Promise<AccessAddress[]> {
  const response = await http.get<AccessAddress[]>('/access/addresses')
  return response.data
}
