export interface Station {
  id: number; stationCode: string; stationName: string; stationOrder: number;
  dataStatus: string; longitude: number | null; latitude: number | null
}
export interface Facility {
  id: number; facilityCode: string; facilityName: string; facilityType: string;
  locationDesc: string | null; paidAreaStatus: string; hasMotherBaby: boolean | null;
  verificationStatus: string; hasVerifiedNavigationTarget: boolean;
  targetType: string | null; targetName: string | null;
  targetLongitude: number | null; targetLatitude: number | null; coordinateSystem: string | null
}

export interface FacilityReferenceCandidate {
  id: number
  candidateCode: string
  candidateType: string
  candidateName: string
  locationDesc: string
  sourceDocumentDate: string
  sourcePdfPageIndex: number
  sourceLegend: string | null
  sourceNote: string | null
  verificationStatus: string
  currentStatus: string
  navigationEligible: boolean
  sourceName: string
  sourceUrl: string
}
