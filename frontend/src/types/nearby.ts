export interface NearbyStationMeta {
  id: number
  station_code: string
  station_name: string
  station_order: number
  longitude: string | number
  latitude: string | number
  coordinate_system: string | null
}

export interface VerifiedFacilityPin {
  facility_id: number
  facility_code: string
  facility_name: string
  facility_type: string
  location_desc: string | null
  longitude: string | number | null
  latitude: string | number | null
  target_name: string | null
  coordinate_system: string | null
  target_verified: boolean
  toilet_gender: string | null
  precision_level?: string | null
  tags?: string[]
  tagsConfirmed?: boolean
  tagBasis?: string
  verification_status?: string
  target_type?: string | null
  straightLineMeters?: number
  hasCoordinate?: boolean
  navEligibility?: string
  locationScope?: string
  scopeLabel?: string
  media?: ToiletMediaRef[]
}

export interface ToiletMediaRef {
  assetId: number
  assetCode: string
  caption: string | null
  sourceNote: string | null
  url: string
}

export interface HistoricalCandidateRow {
  candidate_code: string
  candidate_name: string
  candidate_type: string
  location_desc: string
  source_document_date: string
  source_legend: string | null
  verification_status: string
  is_navigation_eligible: number
  locationScope?: string
  scopeLabel?: string
  media?: ToiletMediaRef[]
}

export interface AmapToiletPoi {
  amapId: string
  name: string
  address: string
  location: string
  longitude: string
  latitude: string
  distanceMeters: string
  typeCode: string
  typeName: string
  poiKind: string
  straightLineMeters?: number
  locationScope?: string
  scopeLabel?: string
  media?: ToiletMediaRef[]
  tel: string
  coordinateSystem: string
  dataSource: string
  verified: boolean
  navigationEligible: boolean
}

export interface NearbyToilets {
  station: NearbyStationMeta
  radiusMeters: number
  radiusPolicy?: string
  center: string
  coordinateSystem: string
  inStationFacilities: VerifiedFacilityPin[]
  verifiedOutsideFacilities?: VerifiedFacilityPin[]
  unknownScopeFacilities?: VerifiedFacilityPin[]
  pendingFacilities?: VerifiedFacilityPin[]
  historicalCandidates: HistoricalCandidateRow[]
  outsideAmapPois: AmapToiletPoi[]
  outsideExcludedBeyondRadius?: number
  candidatesPublicDisplay?: boolean
  counts: {
    inStation: number
    verifiedOutside?: number
    unknownScope?: number
    pending?: number
    historicalCandidates: number
    outside: number
    outsideExcludedBeyondRadius?: number
  }
  outsideSource: string
  notices: string[]
  attribution: string
}

export interface RouteStep {
  instruction: string
  distance: number
  action: string
}

export interface StationGeoItem {
  stationId: number
  stationCode: string
  stationName: string
  state: string
  longitude?: number | string
  latitude?: number | string
  matchedName?: string
  message?: string
}

export interface StationGeoSummary {
  apply: boolean
  totalStations: number
  resolved: number
  failed: number
  rowsUpdated: number
  coordinateSystem: string
  dataStatusAfterApply: string
  warning: string
  items: StationGeoItem[]
}

export interface StationCoordSaveSummary {
  provider: string
  requested: number
  stored: number
  rejected: string[]
  coordinateSystem: string
  dataStatus: string
  warning: string
}
