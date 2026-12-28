export interface Station {
  id: number; stationCode: string; stationName: string; stationOrder: number;
  dataStatus: string; longitude: number | null; latitude: number | null
}

export interface StationDetail extends Station {
  lineName?: string
  isTransfer?: number | boolean | null
  transferLines?: string | null
  verifiedFacilityCount: number
  draftFacilityCount: number
  historicalCandidateCount: number
  publishedRouteCount: number
  coordinateVerified: boolean
}

export interface Facility {
  id: number; facilityCode: string; facilityName: string; facilityType: string;
  locationDesc: string | null; paidAreaStatus: string; hasMotherBaby: boolean | null;
  verificationStatus: string; hasVerifiedNavigationTarget: boolean;
  targetType: string | null; targetName: string | null;
  targetLongitude: number | null; targetLatitude: number | null; coordinateSystem: string | null
}

export interface NavigationTarget {
  id: number; targetType: string; targetName: string; longitude: number; latitude: number;
  coordinateSystem: string; precisionLevel: string; verified: number | boolean; verificationNote: string | null
}

export interface RouteStep {
  stepOrder: number; instruction: string; direction: string | null; landmark: string | null;
  floorDesc: string | null; distanceDesc: string | null; stepNote: string | null;
  photoUrl: string | null; photoStatus: string
}

export interface FacilityRoute {
  id: number; routeName: string; routeType: string | null; startPointDesc: string; endPointDesc: string | null;
  routeStatus: string; verifiedAt: string | null; steps: RouteStep[]
}

export interface FacilityDetail {
  id: number; facilityCode: string; facilityName: string; facilityType: string;
  stationId: number; stationName: string; stationOrder: number;
  inStation: string | null; paidAreaStatus: string; floorDesc: string | null; exitNo: string | null;
  locationDesc: string | null; toiletGender: string | null;
  maleFacilityDesc: string | null; femaleFacilityDesc: string | null;
  hasMotherBaby: string | null; motherBabyLocationDesc: string | null;
  hasAccessibleFacility: string | null; accessibleLocationDesc: string | null;
  operatingStatus: string; openTimeDesc: string | null;
  verificationStatus: string; lastVerifiedAt: string | null; verifiedBy: string | null;
  sourceName: string | null; navTargetNote: string | null;
  navigationTargets: NavigationTarget[]; navigationMode: string; navigationReady: boolean;
  /** VERIFIED = 已核实发布；UNVERIFIED_LEAD = 历史线索，仅开关打开时可见 */
  disclosure?: string;
  routes: FacilityRoute[]
}

export interface FacilityReferenceCandidate {
  id: number; candidateCode: string; candidateType: string; candidateName: string; locationDesc: string;
  sourceDocumentDate: string; sourcePdfPageIndex: number; sourceLegend: string | null; sourceNote: string | null;
  verificationStatus: string; currentStatus: string; navigationEligible: boolean;
  sourceName: string; sourceUrl: string; displayAllowed?: string; redistributionAllowed?: string
}

export interface CandidateAccess {
  stationId: number; total: number; publiclyVisible: number; restricted: number; message: string | null
  sources: Array<{ sourceName: string; permissionStatus: string; displayAllowed: string;
    redistributionAllowed: string; candidateCount: number }>
}

export interface AdminProfile {
  username: string; displayName: string; roleCode: string; roleLabel: string;
  mustChangePassword: boolean; legacyToken: boolean; csrfToken?: string; expiresInSeconds?: number
}

export interface ReviewFragment {
  id: number; rawRecordId: number; fragmentNo: number; rawText: string; proposedFacilityType: string;
  reviewStatus: string; reviewNote: string | null; stationId: number | null; stationCode: string | null;
  stationName: string | null; sourceName: string | null; sourceUrl: string | null;
  sourcePageIndex: string | null; sourceDocumentDate: string | null
}

export interface PagedResult<T> { items: T[]; total: number; page: number; size: number }

export const FEEDBACK_TYPES = [
  { value: 'WRONG_LOCATION', label: '位置不对' },
  { value: 'CLOSED', label: '已经关闭' },
  { value: 'TEMPORARY_UNAVAILABLE', label: '暂时不能用' },
  { value: 'ROUTE_ERROR', label: '路线或照片不对' },
  { value: 'INCOMPLETE', label: '信息不完整' },
  { value: 'OTHER', label: '其他建议' },
] as const
