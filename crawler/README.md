# 数据采集模块

所有命令均从项目根目录执行。

## 1. 安装依赖

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r crawler/requirements.txt
```

## 2. 检查来源与原始资料

```powershell
python -m crawler.main validate-sources
python -m crawler.import_official_reference --dry-run
```

## 3. 导入原始快照（数据库）

确保已执行数据库初始化 SQL 或 V0.2 的数据库迁移，并设置连接变量：

```powershell
$env:MYSQL_HOST = "127.0.0.1"
$env:MYSQL_PORT = "3307"
$env:MYSQL_USER = "metro2_app"
$env:MYSQL_PASSWORD = "你的数据库密码"
$env:MYSQL_DATABASE = "metro2_toilet"
python -m crawler.import_official_reference --apply
```

该命令只写 `data_source`、`crawl_task_log`、`crawl_raw_record`，不会写正式设施、坐标或导航目标。

## 4. 将原始文本拆成审核片段（V0.3）

先预览，不连接数据库：

```powershell
python -m crawler.prepare_review_fragments --dry-run
```

当前24条站点级资料按分号拆分为67条文字片段。67不是厕所数量。该处理不推断设施类别、不提取坐标、不判断当前开放状态。

执行数据库迁移 `database/init/004_fragment_review_workflow.sql`，再执行：

```powershell
python -m crawler.prepare_review_fragments --apply
```

它会从 `crawl_raw_record` 读取原始快照，将片段写入 `crawl_raw_fragment`。重复执行采用来源快照+片段序号幂等，不会重复创建同一个片段。

## 5. OSM候选采集（仍默认禁用）

OSM采集器必须在落实ODbL署名、数据分层、再分发约束并确认实际WGS84范围后，才允许显式执行。它只产生候选地点，不等于站内厕所完整数据。

```powershell
python -m crawler.collect_osm_candidates --bbox SOUTH,WEST,NORTH,EAST --fetch --i-understand-odbl
```

不要使用未核实的示例坐标范围。

## 6. 测试

```powershell
python -m unittest discover -s crawler/tests -v
```

## 7. 事实与合规边界

- 官方参考CSV每站一条，原文可能混合厕所、母婴室、AED等设施。
- 分号切分只是文本分段，不是厕所识别。
- 缺失坐标保持空值，不用站点中心点伪装厕所位置。
- 原始候选不直接进入乘客端；必须经过人工分类、实地核实后才可发布。
- 不绕过登录、验证码、访问控制或平台限制。
- OSM数据必须遵守ODbL；高德数据按高德平台协议使用，不爬取高德POI。

## 8. 广州地铁官方设施PDF历史候选（V0.4）

已根据广州地铁2025年1月公开《卫生间、母婴室和AED信息》资料中的2号线设施分布页，整理出36条历史候选记录，覆盖24个站点。候选数据位于：

`data/reference/guangzhou_metro_line2_facility_candidates_2025_01.csv`

它们不是当前确认的厕所数量。分类参照PDF图例（车站卫生间/站外市政公共卫生间/站外商业场所卫生间/母婴室），所有记录仍标记为 `PENDING_FIELD_VERIFICATION`，没有生成经纬度、没有创建正式设施、不能用于导航。

### 8.1 检查或更新官方PDF

```powershell
python -m crawler.fetch_official_facility_pdf --dry-run
python -m crawler.fetch_official_facility_pdf --fetch
```

PDF抓取器每30天最多自动检查一次，支持ETag/Last-Modified，下载上限25MB；如需强制检查，加 `--force`。下载后的PDF、元数据和文本提取放到 `data/source_snapshots/`，该目录已默认加入 `.gitignore`。

抓取器会提取PDF第3、4页文本，但不会自动识别彩色图例或推断设施类别。如果官方PDF改版、页码变化、页面改成扫描件，脚本会报错/需要人工复核，不会自动覆盖历史候选分类。

### 8.2 导入候选数据到MySQL

先执行数据库迁移 `database/init/005_facility_source_candidate.sql`，然后：

```powershell
python -m crawler.import_facility_candidates --dry-run
python -m crawler.import_facility_candidates --apply
```

导入只写入 `facility_source_candidate` 候选表；不会写入 `metro_facility`，不会写入厕所坐标或高德导航点。

### 8.3 前台展示

乘客查询页把候选数据单独显示为“历史公开资料参考”，明确标记发布日期和待实地核实状态。正式设施计数仍只统计已核实发布的数据；地图只使用已核实导航目标。

注意：当前接口用于本地开发预览。正式公开部署前，必须先确认来源资料的对外展示/再利用条件，并按审核后的许可状态控制候选数据接口。

## 9. OSM路线关系采集器（V0.4）

新增加的 `crawler.collect_osm_line2_candidates` 使用 OSM Wiki 所列广州地铁2号线路线关系 ID `3244073`，先尝试匹配路线关系中的24站节点，再逐站查询450米范围内的 `amenity=toilets`。如匹配站点少于18个，脚本会终止，不会退回到全广州范围查询。

```powershell
python -m crawler.collect_osm_line2_candidates
python -m crawler.collect_osm_line2_candidates --fetch --i-understand-odbl
python -m crawler.collect_osm_line2_candidates --fetch --apply --i-understand-odbl
```

注意：OSM数据是社区众包POI，并不保证完整或准确，也不能证明是地铁站内部厕所。所有记录会进入 `crawl_raw_record` 原始候选区；必须人工核实后才可用于产品。遵守ODbL署名/共享义务；不得把OSM记录的坐标未经坐标系处理直接用于高德地图。

## 10. 实地调查表入库（V0.5）

模板：data/import_template/field_survey_template.csv。
必填列只有 7 项：survey_code、station_code、facility_name、facility_type、location_desc、verifier、verified_date。
其余能填就填，不知道就留空——留空表示未核实，不允许填"无"。

从项目根目录执行：

    python -m crawler.import_field_survey --dry-run
    python -m crawler.import_field_survey --apply

校验内容包含：站点编号是否属于 2 号线、设施类型是否属于厕所范围（AED 等会被拒绝）、
核实人核实日期、三态字段取值、坐标是否在广州范围、经纬度是否填反、
坐标系与坐标来源是否写明（非 GCJ02 会提醒先转换）、route_steps 是否为至少两步的 JSON 数组。

--apply 只会写入 DRAFT 设施草稿、导航目标和路线草稿，并在 crawl_task_log 留一条任务记录。
库里已存在相同 facility_code 时跳过并提示，不会覆盖已发布数据。
草稿和导航目标仍需管理后台确认后才对乘客可见。

## 11. 数据质量检查（V0.5）

    python -m crawler.quality --csv data/import_template/field_survey_template.csv
    python -m crawler.quality --database --json logs/quality.json --strict

检查项：重复记录（同站同名同层、坐标距离小于 30 米）、坐标越界与经纬度颠倒、
坐标系缺失或非 GCJ02、来源缺失、已核实但没有核实时间、核实超过 180 天、
未核实记录把母婴室或无障碍写成"无"、同一设施跨记录取值冲突。

检查器只输出问题清单，不会自动修改或删除数据。

## 12. 测试

    python -m unittest discover -s crawler/tests

共 43 项，覆盖分段器、官方 PDF 抓取、候选导入、OSM 查询构造、参考 CSV 导入、
实地调查校验和数据质量检查。crawler/tests/__init__.py 已补齐，
带 -t crawler 的调用方式同样可用。

## 14. 小红书人工摘录数据（V0.5）

位置：data/manual_clues/xiaohongshu_clues.csv（示例已含 EXAMPLE-001/002，正式使用时删除）
合规与流程说明：docs/22-V0.5-小红书来源评估与人工摘录.md
模板字段说明：data/manual_clues/TEMPLATE.md
迁移：V12__xiaohongshu_manual_source.sql（登记 XIAOHONGSHU_MANUAL 来源）
导入：python -m crawler.import_xhs_clues --dry-run / --apply
测试：crawler/tests/test_xhs_clues_import.py（14 项）
