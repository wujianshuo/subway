package cn.metro2.toilet.dto;

public class StationResponse {
    private final Long id;
    private final String stationCode;
    private final String stationName;
    private final Integer stationOrder;
    private final String dataStatus;
    private final Double longitude;
    private final Double latitude;

    public StationResponse(Long id, String stationCode, String stationName, Integer stationOrder,
                           String dataStatus, Double longitude, Double latitude) {
        this.id = id;
        this.stationCode = stationCode;
        this.stationName = stationName;
        this.stationOrder = stationOrder;
        this.dataStatus = dataStatus;
        this.longitude = longitude;
        this.latitude = latitude;
    }
    public Long getId() { return id; }
    public String getStationCode() { return stationCode; }
    public String getStationName() { return stationName; }
    public Integer getStationOrder() { return stationOrder; }
    public String getDataStatus() { return dataStatus; }
    public Double getLongitude() { return longitude; }
    public Double getLatitude() { return latitude; }
}
