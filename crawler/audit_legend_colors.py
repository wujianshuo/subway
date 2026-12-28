import csv, io, os, re
from pathlib import Path
from collections import defaultdict
import pymupdf

BS = chr(92)
ROOT = Path("D:" + BS + "xiaowu" + BS + "demo" + BS + "subway")
PDF = ROOT / "data" / "source_snapshots" / "guangzhou_metro_facilities_latest.pdf"
CSV_PATH = ROOT / "data" / "reference" / "guangzhou_metro_line2_facility_candidates_2025_01.csv"
OUT = ROOT / "docs" / "23-V0.5-官方PDF图例颜色核对表.md"
DETAIL = ROOT / "docs" / "23-核对明细-逐条颜色证据.md"

LEGEND = {
    (0.0, 0.6, 0.27): ("绿", "STATION_TOILET"),
    (0.0, 0.55, 0.84): ("蓝", "OUTSIDE_COMMERCIAL_TOILET"),
    (0.94, 0.51, 0.0): ("橙", "OUTSIDE_PUBLIC_TOILET"),
    (0.92, 0.33, 0.42): ("粉", "MOTHER_BABY_ROOM"),
}
STATIONS = ["广州南站", "石壁", "会江", "南浦", "洛溪", "南洲", "东晓南", "江泰路",
            "昌岗", "江南西", "市二宫", "海珠广场", "公园前", "纪念堂", "越秀公园",
            "广州火车站", "三元里", "飞翔公园", "白云公园", "白云文化广场", "萧岗",
            "江夏", "黄边", "嘉禾望岗"]

def strip_it(s):
    table = {0x2F74: 0x751F, 0x2F64: 0x6BCD, 0x2F8E: 0x8F66, 0x2F47: 0x51FA,
             0x2F00: 0x4E00, 0x2F20: 0x516C, 0x2F49: 0x53E3}
    return re.sub(r"[^\u4e00-\u9fffA-Za-z0-9]", "",
                  s.translate(table).replace(" ", ""))

def collect(page):
    words = page.get_text("words")
    marks = []
    for d in page.get_drawings():
        f = d.get("fill")
        if not f:
            continue
        rgb = tuple(round(c, 2) for c in f)
        if rgb in LEGEND:
            r = d["rect"]
            if (r.x1 - r.x0) < 30 and (r.y1 - r.y0) < 30:
                marks.append({"y": round((r.y0+r.y1)/2,1), "x": round((r.x0+r.x1)/2,1),
                              "color": LEGEND[rgb][0], "type": LEGEND[rgb][1]})
    lines = {}
    for w in words:
        lines.setdefault(round(w[1] / 4), []).append(w)
    rows = []
    for key in sorted(lines.keys()):
        ws = sorted(lines[key], key=lambda x: x[0])
        cn = [x for x in ws if any(0x4E00 <= ord(c) <= 0x9FFF for c in x[4])]
        if not cn:
            continue
        rows.append({"y": round(ws[0][1], 1),
                     "yc": round((min(x[1] for x in ws)+max(x[3] for x in ws))/2,1),
                     "x": min(x[0] for x in ws),
                     "text": strip_it("".join(x[4] for x in ws)),
                     "raw": " ".join(x[4] for x in ws)[:110]})
    return rows, marks

def main():
    doc = pymupdf.open(PDF)
    pages = {}
    for idx in (2, 3):
        pages[idx + 1] = collect(doc[idx])
    doc.close()

    # 色块 → 最近的中文描述行（y±5、右侧280内）
    mark_pairs = defaultdict(list)
    for page_no, (lines, marks) in pages.items():
        for m in marks:
            cands = []
            for ln in lines:
                if len(ln["text"]) < 4:
                    continue
                dx = ln["x"] - m["x"]
                dy = abs(ln["yc"] - m["y"])
                if 0 <= dx <= 280 and dy <= 5:
                    cands.append((dx, dy, ln))
            cands.sort(key=lambda t: (t[1], t[0]))
            if cands:
                mark_pairs[page_no].append((m, cands[0][2]))

    rows = list(csv.DictReader(CSV_PATH.open("r", encoding="utf-8-sig", newline="")))
    out = ["# 官方PDF图例颜色核对表", "",
           "方法：pymupdf 提取 16x16 图例色块与文字行，色块→右侧最近中文描述行配对（y差≤5pt）。",
           "CSV 候选与配对文字双向匹配：描述分段片段≥4字或站名出现即计分，≥4 分配对。", "",
           "| 候选 | 站 | CSV类型 | CSV图例 | PDF色块 | 页 | 配对文字 | 结论 |",
           "|---|---|---|---|---|---|---|---|"]
    detail = ["# 逐条核对明细", ""]
    stats = {"一致": 0, "不一致": 0, "未配对": 0}
    for row in rows:
        page_no = int(row["source_pdf_page_index"]) + 1
        station = row["station_name"]
        station_n = strip_it(station)
        matched = None
        for m, ln in mark_pairs[page_no]:
            t = ln["text"]
            score = 0
            for seg in re.split(r"[；，]", strip_it(row["location_desc"])):
                if len(seg) >= 4 and seg in t:
                    score += len(seg)
            if station_n in t:
                score += 4
            # 母婴室描述通常很短（站厅非付费区...），降低门槛
            if score >= 4 and (matched is None or score > matched[0]):
                matched = (score, m, ln)
        if matched:
            score, m, ln = matched
            ok = m["type"] == row["candidate_type"]
            verdict = "一致" if ok else "不一致 CSV={} PDF={}".format(row["candidate_type"], m["type"])
            stats["一致" if ok else "不一致"] += 1
            out.append("| {} | {} | {} | {} | {} | {} | {} | {} |".format(
                row["candidate_code"], station, row["candidate_type"], row["source_legend"],
                m["color"], page_no, ln["raw"][:44], verdict))
            detail += ["## {} {}（{}）".format(row["candidate_code"], station, row["candidate_type"]),
                       "- CSV：{}；描述：{}".format(row["source_legend"], row["location_desc"]),
                       "- 色块 {}（y={}）配对文字：{}".format(m["color"], m["y"], ln["raw"]),
                       "- 得分={}；结论：{}".format(score, verdict), ""]
        else:
            stats["未配对"] += 1
            out.append("| {} | {} | {} | {} | 未配对 | {} | | 需人工看图 |".format(
                row["candidate_code"], station, row["candidate_type"], row["source_legend"], page_no))
            detail += ["## {} {}（{}）".format(row["candidate_code"], station, row["candidate_type"]),
                       "- CSV：{}；描述：{}".format(row["source_legend"], row["location_desc"]),
                       "- 结论：未配对（色块反查无匹配文字），需人工看图", ""]
    out += ["", "## 汇总", "", "- 一致 {} / 不一致 {} / 未配对 {}".format(
        stats["一致"], stats["不一致"], stats["未配对"]),
        "", "不一致与未配对条目需人工对照 zoom_p3_*.png / zoom_p4_*.png 确认。",
        "确认后才允许修改 CSV；核对脚本和证据表已留档。"]
    OUT.write_text(chr(10).join(out), encoding="utf-8")
    DETAIL.write_text(chr(10).join(detail), encoding="utf-8")
    print(dict(stats))

if __name__ == "__main__":
    main()
