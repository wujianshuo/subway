"""人工实地调查表解析与校验。

现场采集的数据是本项目唯一可以确认为"当前真实"的来源，因此这里的校验目标是：
宁可退回重填，也不能把没核实的项目写成"没有"。本模块不连接数据库，可离线测试。
"""
from __future__ import annotations

import csv
import json
import re
from dataclasses import dataclass, field as dataclass_field
from datetime import date, datetime
from pathlib import Path

# 与 database/migration V2 的站点编号保持一致；改名或增站时要同步。
STATION_CODES = {f"GZ2-{n:03d}" for n in range(1, 25)}

FACILITY_TYPES = {"TOILET", "ACCESSIBLE_TOILET", "MOTHER_BABY_ROOM", "PUBLIC_TOILET"}
# AED 等急救设备不属于厕所查询范围，导入时拒绝，避免污染设施清单。
REJECTED_TYPES = {"AED", "FIRST_AID_KIT", "EXIT", "ESCALATOR", "UNKNOWN"}

TRI_STATE = {"YES", "NO", "UNKNOWN"}
PAID_AREA = {"IN", "OUT", "UNKNOWN"}
OPERATING = {"OPEN", "CLOSED", "TEMPORARY_CLOSED", "UNKNOWN"}
COORDINATE_SYSTEMS = {"GCJ02", "WGS84", "BD09"}
NAV_TARGET_TYPES = {"STATION_EXIT", "STATION_ENTRANCE", "FACILITY", "LANDMARK"}

# 广州市大致范围：经度 112.80-114.10，纬度 22.40-23.95。超出范围的坐标一律要求复核，不直接入库。
LON_RANGE = (112.80, 114.10)
LAT_RANGE = (22.40, 23.95)

REQUIRED_COLUMNS = [
    "survey_code", "station_code", "facility_name", "facility_type",
    "location_desc", "verifier", "verified_date",
]

OPTIONAL_COLUMNS = [
    "floor_desc", "exit_no", "in_station", "paid_area_status", "toilet_gender",
    "male_facility_desc", "female_facility_desc", "has_mother_baby", "mother_baby_location",
    "has_accessible_facility", "accessible_location", "operating_status", "open_time_desc",
    "longitude", "latitude", "coordinate_system", "coord_source",
    "nav_target_type", "nav_target_name", "photo_files", "route_name", "route_steps", "notes",
]

ALL_COLUMNS = REQUIRED_COLUMNS + OPTIONAL_COLUMNS

_TRUE = {"yes", "y", "true", "1", "有", "是", "站内", "付费区内"}
_FALSE = {"no", "n", "false", "0", "无", "否", "站外", "付费区外"}


WORD_MAP = {"付费区内": "IN", "付费区外": "OUT", "站内": "YES",
            "站外": "NO", "有": "YES", "无": "NO", "是": "YES", "否": "NO",
            "正常": "OPEN", "关闭": "CLOSED", "暂停使用": "TEMPORARY_CLOSED",
            "未知": "UNKNOWN", "未核实": "UNKNOWN"}


def _tri_state(value: str) -> str:
    """把现场表里的中文答案归一为代码值；识别不了时返回大写原文，交给取值白名单判断。"""
    text = (value or "").strip()
    if not text:
        return "UNKNOWN"
    if text in WORD_MAP:
        return WORD_MAP[text]
    lowered = text.lower()
    if lowered in _TRUE:
        return "YES"
    if lowered in _FALSE:
        return "NO"
    return text.upper()


@dataclass
class SurveyRow:
    line_no: int
    data: dict
    errors: list = dataclass_field(default_factory=list)
    warnings: list = dataclass_field(default_factory=list)

    @property
    def ok(self) -> bool:
        return not self.errors

    @property
    def station_code(self) -> str:
        return self.data["station_code"]

    @property
    def facility_code(self) -> str:
        return "FIELD-" + self.data["survey_code"]


def read_survey(csv_path) -> list:
    path = Path(csv_path)
    if not path.exists():
        raise FileNotFoundError(f"找不到实地调查表：{path}")
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        reader = csv.DictReader(handle)
        missing = [name for name in REQUIRED_COLUMNS if name not in (reader.fieldnames or [])]
        if missing:
            raise ValueError("实地调查表缺少必填列：" + "、".join(missing))
        rows = []
        for index, raw in enumerate(reader, start=2):
            cleaned = {key: (value or "").strip() for key, value in raw.items() if key}
            if not any(cleaned.get(name) for name in REQUIRED_COLUMNS):
                continue
            rows.append(SurveyRow(line_no=index, data=cleaned))
    return rows


def validate_row(row: SurveyRow) -> SurveyRow:
    data = row.data
    errors = row.errors
    warnings = row.warnings

    survey_code = data.get("survey_code", "")
    if not re.fullmatch(r"[A-Za-z0-9_.-]{2,40}", survey_code):
        errors.append("survey_code 必须是2到40位的字母、数字、下划线、点或短横线")

    station_code = data.get("station_code", "")
    if station_code not in STATION_CODES:
        errors.append(f"station_code {station_code!r} 不在广州地铁2号线的24个站点编号内")

    facility_name = data.get("facility_name", "")
    if not facility_name:
        errors.append("facility_name 不能为空")
    if len(facility_name) > 150:
        errors.append("facility_name 超过150字")

    facility_type = (data.get("facility_type") or "").strip().upper()
    if facility_type in REJECTED_TYPES:
        errors.append(f"facility_type={facility_type} 不属于厕所查询范围，请改用厕所或母婴室类别")
    elif facility_type not in FACILITY_TYPES:
        errors.append("facility_type 只能是 " + "、".join(sorted(FACILITY_TYPES)))

    location_desc = data.get("location_desc", "")
    if len(location_desc) < 4:
        errors.append("location_desc 至少4个字，需要能指向具体位置")
    if len(location_desc) > 1000:
        errors.append("location_desc 超过1000字")
    for vague in ("附近", "旁边", " somewhere"):
        if vague in location_desc and len(location_desc) < 10:
            warnings.append("位置描述过于笼统，建议补充楼层、方向和参照物")
            break

    verifier = data.get("verifier", "")
    if not verifier:
        errors.append("verifier 必须填写实地核实人，便于后续追溯")

    verified_date = data.get("verified_date", "")
    try:
        parsed = datetime.strptime(verified_date, "%Y-%m-%d").date()
        if parsed > date.today():
            errors.append("verified_date 不能晚于今天")
        if (date.today() - parsed).days > 365:
            warnings.append("核实日期已超过一年，建议复核现场情况")
    except ValueError:
        errors.append("verified_date 必须使用 YYYY-MM-DD 格式")

    for column, allowed in (
        ("in_station", TRI_STATE),
        ("paid_area_status", PAID_AREA),
        ("operating_status", OPERATING),
        ("has_mother_baby", TRI_STATE),
        ("has_accessible_facility", TRI_STATE),
    ):
        raw_value = data.get(column, "")
        normalised = _tri_state(raw_value)
        if not raw_value:
            # 空值表示"未核实"，由后端保持 NULL，不等同于"没有"。
            data[column] = ""
            continue
        if column == "in_station":
            normalised = normalised if normalised in TRI_STATE else _tri_state({"站内": "YES", "站外": "NO"}.get(raw_value, raw_value))
        if normalised not in allowed:
            errors.append(f"{column}={raw_value!r} 取值无效，可选：{ '、'.join(sorted(allowed)) }（留空表示未核实）")
        else:
            data[column] = normalised

    _validate_coordinates(data, errors, warnings)

    nav_type = (data.get("nav_target_type") or "").strip().upper()
    if nav_type and nav_type not in NAV_TARGET_TYPES:
        errors.append("nav_target_type 只能是 " + "、".join(sorted(NAV_TARGET_TYPES)))

    steps_raw = data.get("route_steps", "")
    if steps_raw:
        try:
            steps = json.loads(steps_raw)
        except json.JSONDecodeError:
            errors.append("route_steps 必须是 JSON 数组")
        else:
            if not isinstance(steps, list) or len(steps) < 2:
                errors.append("route_steps 至少包含2个步骤")
            else:
                for position, step in enumerate(steps, start=1):
                    if not isinstance(step, dict) or not (step.get("instruction") or "").strip():
                        errors.append(f"route_steps 第{position}项缺少 instruction")
    return row


def _validate_coordinates(data: dict, errors: list, warnings: list) -> None:
    lon_text = data.get("longitude", "")
    lat_text = data.get("latitude", "")
    if not lon_text and not lat_text:
        if data.get("nav_target_type"):
            warnings.append("填写了导航目标但没有坐标，乘客端只能使用站内路线")
        return
    if not (lon_text and lat_text):
        errors.append("经纬度必须同时填写，或同时留空")
        return
    try:
        longitude = float(lon_text)
        latitude = float(lat_text)
    except ValueError:
        errors.append("经纬度必须是数字")
        return
    if not (LON_RANGE[0] <= longitude <= LON_RANGE[1] and LAT_RANGE[0] <= latitude <= LAT_RANGE[1]):
        errors.append(
            f"坐标 {longitude},{latitude} 超出广州市范围，请确认是否填反了经纬度或选错城市")
    if abs(longitude) < abs(latitude):
        warnings.append("经度小于纬度，疑似经纬度顺序填反")
    system = (data.get("coordinate_system") or "").strip().upper()
    if not system:
        errors.append("有坐标时必须填写 coordinate_system（GCJ02/WGS84/BD09）")
    elif system not in COORDINATE_SYSTEMS:
        errors.append("coordinate_system 只能是 " + "、".join(sorted(COORDINATE_SYSTEMS)))
    elif system != "GCJ02":
        warnings.append(f"坐标系为 {system}，入库前必须转换为高德使用的 GCJ02 并复核")
    if not data.get("coord_source"):
        errors.append("有坐标时必须填写 coord_source，说明坐标是现场GPS采集还是图上拾取")


def validate_rows(rows: list) -> tuple:
    seen = {}
    for row in rows:
        validate_row(row)
        code = row.data.get("survey_code")
        if code in seen:
            row.errors.append(f"survey_code {code} 与第{seen[code]}行重复")
        else:
            seen[code] = row.line_no
    errors = sum(len(row.errors) for row in rows)
    warnings = sum(len(row.warnings) for row in rows)
    return rows, errors, warnings


def load_and_validate(csv_path) -> tuple:
    return validate_rows(read_survey(csv_path))


def summarise(rows: list) -> dict:
    valid = [row for row in rows if row.ok]
    return {
        "total": len(rows),
        "valid": len(valid),
        "rejected": len(rows) - len(valid),
        "with_coordinates": sum(1 for row in valid if row.data.get("longitude")),
        "with_routes": sum(1 for row in valid if row.data.get("route_steps")),
        "unverified_fields": sum(
            1 for row in valid for key in ("has_mother_baby", "has_accessible_facility", "paid_area_status")
            if not row.data.get(key)
        ),
    }
