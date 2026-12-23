import axios from 'axios'

const http = axios.create({ baseURL: '/api/v1', timeout: 15000 })

function adminConfig(token: string) {
  return { headers: { 'X-Admin-Token': token } }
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

export async function getReviewFragments(token: string) {
  const response = await http.get<{ items: ReviewFragment[]; total: number; page: number; size: number }>(
    '/admin/review/fragments', adminConfig(token),
  )
  return response.data
}

export async function decideReviewFragment(token: string, fragmentId: number, payload: {
  action: 'CREATE_FACILITY' | 'EXCLUDE' | 'NEEDS_SPLIT'
  facilityType?: string
  facilityName?: string
  locationDesc?: string
  reviewer: string
  note?: string
}) {
  const response = await http.post(`/admin/review/fragments/${fragmentId}/decision`, payload, adminConfig(token))
  return response.data
}

export async function splitReviewFragment(token: string, fragmentId: number, parts: string[], reviewer: string, note: string) {
  const response = await http.post(
    `/admin/review/fragments/${fragmentId}/split`, { parts, reviewer, note }, adminConfig(token),
  )
  return response.data
}

export async function getDraftFacilities(token: string) {
  const response = await http.get<DraftFacility[]>('/admin/review/facilities', adminConfig(token))
  return response.data
}

export async function publishDraftFacility(token: string, facilityId: number, reviewer: string, verificationNote: string) {
  const response = await http.post(
    `/admin/review/facilities/${facilityId}/publish`,
    { reviewer, verificationNote, confirmedCurrent: true },
    adminConfig(token),
  )
  return response.data
}
