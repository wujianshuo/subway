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
