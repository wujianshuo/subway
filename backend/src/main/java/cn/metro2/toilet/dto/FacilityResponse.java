package cn.metro2.toilet.dto;

public class FacilityResponse {
    private final Long id;
    private final String facilityCode;
    private final String facilityName;
    private final String facilityType;
    private final String locationDesc;
    private final String paidAreaStatus;
    private final Boolean hasMotherBaby;
    private final String verificationStatus;
    private final boolean hasVerifiedNavigationTarget;
    private final String targetType;
    private final String targetName;
    private final Double targetLongitude;
    private final Double targetLatitude;
    private final String coordinateSystem;

    public FacilityResponse(Long id, String facilityCode, String facilityName, String facilityType,
            String locationDesc, String paidAreaStatus, Boolean hasMotherBaby, String verificationStatus,
            boolean hasVerifiedNavigationTarget, String targetType, String targetName,
            Double targetLongitude, Double targetLatitude, String coordinateSystem) {
        this.id = id;
        this.facilityCode = facilityCode;
        this.facilityName = facilityName;
        this.facilityType = facilityType;
        this.locationDesc = locationDesc;
        this.paidAreaStatus = paidAreaStatus;
        this.hasMotherBaby = hasMotherBaby;
        this.verificationStatus = verificationStatus;
        this.hasVerifiedNavigationTarget = hasVerifiedNavigationTarget;
        this.targetType = targetType;
        this.targetName = targetName;
        this.targetLongitude = targetLongitude;
        this.targetLatitude = targetLatitude;
        this.coordinateSystem = coordinateSystem;
    }

    public Long getId() { return id; }
    public String getFacilityCode() { return facilityCode; }
    public String getFacilityName() { return facilityName; }
    public String getFacilityType() { return facilityType; }
    public String getLocationDesc() { return locationDesc; }
    public String getPaidAreaStatus() { return paidAreaStatus; }
    public Boolean getHasMotherBaby() { return hasMotherBaby; }
    public String getVerificationStatus() { return verificationStatus; }
    public boolean isHasVerifiedNavigationTarget() { return hasVerifiedNavigationTarget; }
    public String getTargetType() { return targetType; }
    public String getTargetName() { return targetName; }
    public Double getTargetLongitude() { return targetLongitude; }
    public Double getTargetLatitude() { return targetLatitude; }
    public String getCoordinateSystem() { return coordinateSystem; }
}
