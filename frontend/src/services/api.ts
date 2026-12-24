import axios from 'axios'
import type { Facility, FacilityReferenceCandidate, Station } from '../types'
const http = axios.create({ baseURL: '/api/v1', timeout: 10000 })
export async function getStations(keyword = ''): Promise<Station[]> {
  const response = await http.get<Station[]>('/stations', { params: keyword ? { q: keyword } : {} })
  return response.data
}
export async function getStationFacilities(stationId: number): Promise<Facility[]> {
  const response = await http.get<Facility[]>(`/stations/${stationId}/facilities`)
  return response.data
}

export async function getStationFacilityCandidates(stationId: number): Promise<FacilityReferenceCandidate[]> {
  const response = await http.get<FacilityReferenceCandidate[]>(`/stations/${stationId}/facility-candidates`)
  return response.data
}

import type { NearbyToilets } from '../types/nearby'

function apiErrorMessage(cause: unknown, fallback: string) {
  if (axios.isAxiosError(cause)) {
    const payload = cause.response?.data as { message?: string; error?: string } | undefined
    if (payload?.message) return payload.message
  }
  return cause instanceof Error ? cause.message : fallback
}

export async function getNearbyToilets(stationId: number, radius = 500): Promise<NearbyToilets> {
  try {
    const response = await http.get<NearbyToilets>(`/stations/${stationId}/nearby-toilets`, { params: { radius } })
    return response.data
  } catch (cause) {
    throw new Error(apiErrorMessage(cause, '周边厕所检索失败。'))
  }
}
export interface GuidanceResult {
  guidance: string
  templateText: string
  generatedBy: string
  disclaimer: string
  aiHint?: string
}

export async function requestGuidance(payload: {
  stationName: string
  toiletName: string
  scopeLabel: string
  distanceMeters: number | null
  steps: string[]
}): Promise<GuidanceResult> {
  const response = await http.post<GuidanceResult>('/ai/guidance', payload, {
    headers: { 'Content-Type': 'application/json' },
  })
  return response.data
}

export interface AccessAddress {
  name: string
  ip: string
  hotspot: boolean
}

export async function getAccessAddresses(): Promise<AccessAddress[]> {
  const response = await http.get<AccessAddress[]>('/access/addresses')
  return response.data
}
