"""正式设施数据质量检查。

只做能落地判断的检查项：重复记录、坐标异常、坐标系缺失、来源缺失、数据过期、
未知字段被写成"无"、跨来源取值冲突。检查结果只输出问题清单，不自动修改数据。
"""
from __future__ import annotations

from dataclasses import dataclass, field as dataclass_field
from datetime import date, datetime
from math import asin, cos, radians, sin, sqrt

LON_RANGE = (112.80, 114.10)
LAT_RANGE = (22.40, 23.95)
# 2号线站间距离一般在1-2公里，两条"厕所"相距不足30米时按疑似重复处理。
DUPLICATE_METERS = 30.0

SEVERITY_ERROR = "ERROR"
SEVERITY_WARN = "WARN"


@dataclass
class Issue:
    check: str
    severity: str
    record: str
    message: str

    def as_dict(self) -> dict:
        return {"check": self.check, "severity": self.severity, "record": self.record, "message": self.message}


@dataclass
class QualityReport:
    issues: list = dataclass_field(default_factory=list)
    checked: int = 0

    def add(self, check: str, severity: str, record: str, message: str) -> None:
        self.issues.append(Issue(check, severity, record, message))

    @property
    def errors(self) -> list:
        return [issue for issue in self.issues if issue.severity == SEVERITY_ERROR]

    @property
    def warnings(self) -> list:
        return [issue for issue in self.issues if issue.severity == SEVERITY_WARN]

    def as_dict(self) -> dict:
        return {
            "checked": self.checked,
            "errors": len(self.errors),
            "warnings": len(self.warnings),
            "issues": [issue.as_dict() for issue in self.issues],
        }


def haversine_meters(lon1: float, lat1: float, lon2: float, lat2: float) -> float:
    radius = 6_371_000.0
    d_lat = radians(lat2 - lat1)
    d_lon = radians(lon2 - lon1)
    a = sin(d_lat / 2) ** 2 + cos(radians(lat1)) * cos(radians(lat2)) * sin(d_lon / 2) ** 2
    return 2 * radius * asin(sqrt(a))


def _as_float(value):
    try:
        if value in (None, ""):
            return None
        return float(value)
    except (TypeError, ValueError):
        return None


def _parse_date(value):
    if not value:
        return None
    if isinstance(value, datetime):
        return value.date()
    if isinstance(value, date):
        return value
    text = str(value)[:10]
    try:
        return datetime.strptime(text, "%Y-%m-%d").date()
    except ValueError:
        return None


def check_records(records: list, today=None) -> QualityReport:
    """records 为字典列表，字段名与 metro_facility / 导航目标一致（驼峰或下划线均可）。"""
    report = QualityReport(checked=len(records))
    today = today or date.today()

    def value(record, *names, default=None):
        for name in names:
            if name in record and record[name] not in (None, ""):
                return record[name]
            if name in record:
                return record[name]
        return default

    for record in records:
        code = str(value(record, "facility_code", "facilityCode", default="?"))

        if not value(record, "source_id", "sourceId"):
            report.add("来源可追溯", SEVERITY_ERROR, code, "设施没有关联数据来源，无法追溯出处，禁止对外发布")

        name = str(value(record, "facility_name", "facilityName", default=""))
        if not name:
            report.add("必填字段", SEVERITY_ERROR, code, "设施名称为空")

        status = str(value(record, "verification_status", "verificationStatus", default="")).upper()
        if status == "VERIFIED":
            verified_at = _parse_date(value(record, "last_verified_at", "lastVerifiedAt"))
            if verified_at is None:
                report.add("核实完整性", SEVERITY_ERROR, code, "标记为已核实但没有核实时间")
            else:
                age_days = (today - verified_at).days
                if age_days > 180:
                    report.add("数据新鲜度", SEVERITY_WARN, code,
                               f"核实已超过{age_days}天，建议现场复核")
                if age_days < 0:
                    report.add("数据新鲜度", SEVERITY_ERROR, code, "核实时间晚于当前日期")

        # 未知不等于没有：未核实却被写成"无"的字段要退回复核。
        for column, label in (
            (("has_mother_baby", "hasMotherBaby"), "母婴室"),
            (("has_accessible_facility", "hasAccessibleFacility"), "无障碍设施"),
        ):
            flag = value(record, *column)
            if status != "VERIFIED" and flag in (0, "0", False, "NO"):
                report.add("未知当作没有", SEVERITY_ERROR, code,
                           f"未核实记录的{label}被写成『无』，应保留为未核实")

        paid = str(value(record, "paid_area_status", "paidAreaStatus", default="")).upper()
        if paid == "UNKNOWN" and status == "VERIFIED":
            report.add("核实完整性", SEVERITY_WARN, code, "已核实但仍在付费区字段保留未知")

        longitude = _as_float(value(record, "longitude"))
        latitude = _as_float(value(record, "latitude"))
        system = str(value(record, "coordinate_system", "coordinateSystem", default="")).upper()
        if longitude is not None and latitude is not None:
            if not (LON_RANGE[0] <= longitude <= LON_RANGE[1]
                    and LAT_RANGE[0] <= latitude <= LAT_RANGE[1]):
                report.add("坐标范围", SEVERITY_ERROR, code,
                           f"坐标 {longitude},{latitude} 超出广州市范围")
            if abs(longitude) < abs(latitude):
                report.add("坐标范围", SEVERITY_ERROR, code, "经度小于纬度，疑似经纬度顺序填反")
            if not system:
                report.add("坐标系", SEVERITY_ERROR, code, "存在坐标但没有记录坐标系")
            elif system not in ("GCJ02", "WGS84", "BD09"):
                report.add("坐标系", SEVERITY_ERROR, code, f"未识别的坐标系 {system}")
            elif system != "GCJ02":
                report.add("坐标系", SEVERITY_WARN, code,
                           f"坐标系为 {system}，用于高德显示前必须转换并复核")
        elif status == "VERIFIED" and str(value(record, "in_station", "inStation", default="")).upper() == "YES":
            report.add("导航目标", SEVERITY_WARN, code, "站内设施已核实但没有坐标，乘客端只能使用站内路线")

    _check_duplicates(records, report, value)
    _check_conflicts(records, report, value)
    return report


def _check_duplicates(records: list, report: QualityReport, value) -> None:
    keyed = {}
    for record in records:
        code = str(value(record, "facility_code", "facilityCode", default="?"))
        key = (
            str(value(record, "station_id", "stationId", default="")),
            str(value(record, "facility_name", "facilityName", default="")).strip(),
            str(value(record, "floor_desc", "floorDesc", default="")).strip(),
        )
        if key[1]:
            if key in keyed:
                report.add("重复记录", SEVERITY_WARN, code,
                           f"与 {keyed[key]} 的站名+楼层+名称相同，需确认是否同一处厕所")
            else:
                keyed[key] = code

    located = []
    for record in records:
        longitude = _as_float(value(record, "longitude"))
        latitude = _as_float(value(record, "latitude"))
        if longitude is not None and latitude is not None:
            located.append((str(value(record, "facility_code", "facilityCode", default="?")),
                            str(value(record, "station_id", "stationId", default="")), longitude, latitude))
    for index in range(len(located)):
        for other in range(index + 1, len(located)):
            first_code, first_station, lon1, lat1 = located[index]
            second_code, second_station, lon2, lat2 = located[other]
            if first_station != second_station or first_code == second_code:
                continue
            distance = haversine_meters(lon1, lat1, lon2, lat2)
            if distance < DUPLICATE_METERS:
                report.add("重复记录", SEVERITY_WARN, first_code,
                           f"与 {second_code} 相距仅{distance:.1f}米，需人工确认是否重复采集")


def _check_conflicts(records: list, report: QualityReport, value) -> None:
    grouped = {}
    for record in records:
        key = (
            str(value(record, "station_id", "stationId", default="")),
            str(value(record, "facility_name", "facilityName", default="")).strip(),
        )
        if not key[1]:
            continue
        grouped.setdefault(key, []).append(record)
    for (station, name), group in grouped.items():
        if len(group) < 2:
            continue
        for column, label in (
            (("paid_area_status", "paidAreaStatus"), "付费区"),
            (("operating_status", "operatingStatus"), "开放状态"),
            (("has_mother_baby", "hasMotherBaby"), "母婴室"),
        ):
            observed = {str(value(record, *column)) for record in group if value(record, *column) not in (None, "", "UNKNOWN")}
            if len(observed) > 1:
                codes = [str(value(record, "facility_code", "facilityCode", default="?")) for record in group]
                report.add("来源冲突", SEVERITY_ERROR, ",".join(codes),
                           f"{station} {name} 的{label}取值不一致：{ '、'.join(sorted(observed)) }，需人工判定")
