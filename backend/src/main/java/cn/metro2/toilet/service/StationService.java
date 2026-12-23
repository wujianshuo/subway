package cn.metro2.toilet.service;

import cn.metro2.toilet.dto.StationResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class StationService {
    private final JdbcTemplate jdbcTemplate;

    public StationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<StationResponse> listStations(String keyword) {
        String sql = "SELECT id, station_code, station_name, station_order, "
                + "data_status, longitude, latitude FROM metro_station "
                + "WHERE (? IS NULL OR station_name LIKE CONCAT('%', ?, '%')) "
                + "ORDER BY station_order";
        return jdbcTemplate.query(sql, (rs, rowNum) -> new StationResponse(
                rs.getLong("id"), rs.getString("station_code"), rs.getString("station_name"),
                rs.getInt("station_order"), rs.getString("data_status"),
                rs.getObject("longitude", Double.class), rs.getObject("latitude", Double.class)
        ), keyword, keyword);
    }
}
