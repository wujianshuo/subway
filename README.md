# 广州地铁2号线厕所查询与导航系统

版本：V0.5.0  
项目状态：已具备正式业务能力、后台安全管理、自动化测试与容器化部署；仍然没有经过实地核实的厕所数据、
厕所坐标和照片路线，因此还不能作为对外发布版本。完成情况见 docs/21-V0.5-任务交付清单.md，
缺口与上线条件见 docs/20-V0.5-已知问题与上线验收清单.md。

## 1. 项目目标

建设一个手机优先的网页工具：选择广州地铁2号线站点 → 查询厕所设施 → 在网页高德地图查看已核实的地图目标 → 必要时尝试唤起高德地图 APP → 对站内厕所提供照片/文字路线。

## 2. 当前技术基线

- Java 8 字节码；构建与运行支持 JDK 8 / 11 / 17（CI 三个版本都跑）
- Spring Boot 2.7.18（2.x 已停止社区维护，升级评估见 docs/14）
- Maven，或直接使用仓库内的 mvnw
- MySQL 8.x（开发用容器 mysql:8.4）
- Vue 3 + TypeScript + Vite + Vitest
- Python 3.11+
- 高德地图 JS API 2.0 + URI API
- Flyway 数据库版本管理
- Docker Compose + Nginx（HTTPS）

Spring Boot 2.7.18 官方最低要求为 Java 8；本兼容分支已将后端源码与依赖调整为 Java 8 可运行。

## 3. 仓库结构

```text
metro2-toilet-system/
├─ backend/       Spring Boot REST API
├─ frontend/      Vue 3 手机端网页
├─ crawler/       多来源采集适配器与数据处理
├─ backend/src/main/resources/db/migration/  Flyway 结构脚本 V1-V11
├─ data/          导入模板；不放置未核实的厕所数据
├─ deploy/        Docker Compose / Nginx 部署文件
└─ docs/          需求、架构、数据治理、开发计划
```

## 4. 本地启动

### 4.1 环境

安装：JDK 8/11/17 任一、Node.js 20+、Python 3.11+、Docker Desktop。Maven 可以不装，用 backend 下的 mvnw。

确认：

```bash
java -version
mvn -version
node -v
npm -v
docker --version
python --version
```

### 4.2 启动 MySQL

在项目根目录：

```bash
copy deploy.env.example deploy.env
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml --env-file deploy/.env up -d mysql
```

Windows PowerShell 也可直接执行同一条命令。首次初始化会自动执行 `database/init/` 下的 SQL。若以后修改初始化 SQL，已有 MySQL 数据卷不会自动重跑；开发阶段需要清空数据卷时可执行 `docker compose --env-file deploy/.env.example -f deploy/docker-compose.yml down -v`（会删除本地数据库数据，请谨慎）。

默认开发数据库：`metro2_toilet`，用户：`metro2_app`。开发密码可在 `deploy/.env.example` 查看；正式使用前必须修改。

### 4.3 启动后端

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

���� Flyway ���������������� database/init ���
������������������������������

```powershell
$env:ADMIN_BOOTSTRAP_USERNAME = "�����"
$env:ADMIN_BOOTSTRAP_PASSWORD = "��12����������"
```

后端地址：`http://localhost:8080`

接口：

- `GET /api/v1/health`
- `GET /api/v1/stations`
- `GET /api/v1/stations/{stationId}/facilities`
- `GET /api/v1/facilities/map`

### 4.4 启动前端

```powershell
cd frontend
npm ci             # � package-lock.json ��
npm run dev
npm run test:unit    # Vitest ����
npm run build        # ���� + ����
```

访问：`http://localhost:5173`

复制 `frontend/.env.example` 为 `frontend/.env.local`，填入高德 Web 端 JS API Key 和安全密钥。该方式只供本地开发验证；正式部署须按高德安全密钥文档配置 Nginx/服务端代理，不要把安全密钥明文打包进生产前端。密钥不要提交到 Git。

### 4.5 运行爬虫模块

从项目根目录执行：

```bash
python -m venv .venv
# Windows PowerShell: .venv\Scripts\Activate.ps1
# macOS/Linux: source .venv/bin/activate
pip install -r crawler/requirements.txt
python -m crawler.main validate-sources
python -m crawler.import_official_reference --dry-run
```

当前没有被批准并启用的网络数据源，所以默认不抓取任何网站。采集器只有在完成许可核验、范围配置和明确执行后才会联网。更完整的命令见 `crawler/README.md`。

## 5. 重要事实边界

- 起始仓库只含2号线站点名称候选清单，不含厕所数据。
- 站点坐标、厕所坐标、厕所数量、母婴室状态均为空/待核实，不得自行填充推测值。
- 高德地图只提供地图展示与导航能力；高德 POI 结果不应被视为站内厕所完整数据集。
- 站内厕所不能默认用地铁站中心坐标导航。没有准确厕所坐标时，导航到已核实的站外入口/可到达点，并显示站内路线。
- 微信内置浏览器不保证可以唤起高德 APP；网页地图和站内指引必须作为备用路径。
- OpenStreetMap 数据使用须遵守 ODbL 署名及再分发要求；高德数据应按高德平台协议使用，不得未经许可爬取和独立存储。

## 5.1 管理后台

后台不再使用单一令牌。使用管理员账号登录，四类角色：超级管理员、数据管理员、数据审核员、数据发布审核员。
数据审核员只做分类和变更申请，发布与审批由发布审核员完成；审核人取登录账号，前端填写的 reviewer 不生效。
权限矩阵见 docs/15-V0.5-管理后台认证与权限设计.md。开发期 X-Admin-Token 默认关闭，生产强制关闭。

## 5.2 数据边界

- 乘客端只展示已核实发布的设施；未核实字段返回 null，页面显示未核实而不是无。
- 没有核实坐标时不提供导航，不用站点中心点代替厕所位置；目标是出入口时提示到站后按站内路线寻路。
- 历史资料候选按来源 display_allowed 过滤，未获许可的只能在后台查阅。
- 照片通过隐私审核后才输出，上传时自动清理 JPEG EXIF。

## 5.3 测试与验证

    powershell -File scripts/env-check.ps1        # 环境检查
    backend\mvnw.cmd -B verify                    # 后端单元与数据库集成测试
    cd frontend; npm run check:dev              # 开发模式编译检查
    powershell -File scripts/smoke-test.ps1       # 48 项接口冒烟与安全检查
    node scripts/loadtest.mjs --concurrency 100   # 接口压测
    python scripts/verify_routes_photos.py --password 后台口令   # 路线与照片端到端联调
    python -m unittest discover -s crawler/tests  # 采集与校验测试

执行结果见 docs/18-V0.5-测试记录.md。

## 6. 当前版本完成情况

- [x] 仓库目录和技术基线
- [x] MySQL 初始数据结构
- [x] 2号线24个站点名称候选种子（无坐标，待官方复核）
- [x] 数据源候选登记表（均未自动启用）
- [x] 后端基础查询接口
- [x] 前端站点选择和厕所列表骨架
- [x] 高德地图加载及导航调用骨架
- [x] Python 采集插件骨架（默认 dry-run，不联网）
- [x] 官方公开PDF候选记录转录和导入程序（原始区，不是正式设施）
- [x] OSM Overpass候选采集器（默认禁用，待小范围bbox及ODbL方案）
- [ ] 官方/政府/开放数据源逐个完成许可和字段核验
- [ ] 厕所数据采集、实地核实及坐标采集
- [x] 原始资料分段、后台人工审核、设施草稿与实地核实发布流程
- [ ] 月度同步任务与自动变更审核
- [ ] 照片路线录入和前台展示完善

详见 `docs/07-开发路线与验收标准.md`。

## 7. V0.2 数据源调查与导入准备

2026-12-23完成首轮数据源核验，核验结论见本节下列条目；补充来源核对见 `docs/source-review/2026-12-23-补充来源核对-MetroMan.md`。独立的《数据源核验报告》尚未单独归档。

- 已把广州地铁2025年1月公开《卫生间、母婴室和AED信息》资料中2号线24个站点的原始表格文字转录为 `data/reference/gzmetro_line2_guide_2025_01_raw.csv`。
- 这24条是站点级原始候选记录，不是24个厕所。表格包含多类设施，必须先人工对照PDF图例复核，不能直接作为厕所设施展示。
- 已新增人工参考CSV导入器：`python -m crawler.import_official_reference --dry-run`；确认数据库环境后才运行 `--apply`。导入目标仅为 `crawl_raw_record` 原始区。
- 已新增OSM Overpass采集器，但默认禁用；需要先给定经过核实的WGS84小范围bbox并落地ODbL署名/数据分层要求。
- 广州市公共数据开放平台尚未找到并验证与2号线厕所匹配的数据集ID，不能把“尚未找到”误写成“平台没有”。
- 高德只用于地图展示和导航，不作为未经授权的POI批量数据来源。

数据采集模块命令与测试说明见 `crawler/README.md`。

### 4.6 已有数据库卷的迁移提醒

如果你之前已经启动过 MySQL，Docker 初始化目录不会自动执行后来新增的 SQL。请先备份数据库，再按实际版本依次执行尚未运行的迁移文件。V0.2 已有数据库需要确认执行 `003_source_governance.sql`；V0.3 需要执行 `004_fragment_review_workflow.sql`。

```powershell
Get-Content .\database\init\004_fragment_review_workflow.sql | docker exec -i metro2-toilet-mysql mysql -uroot -p你的root密码
```

若你改过数据库 root 密码，请替换命令中的密码。不要在不清楚数据卷内容时执行 `docker compose down -v`，它会删除数据库卷。


## 8. V0.3 原始资料解析与人工审核

详见 `docs/10-V0.3-原始资料解析与人工审核流程.md`。

本版本把24条站点级原始参考记录按分号切分为67条待审核文本片段。67条不是厕所数量。分段程序不会自动识别厕所/母婴室/AED，不会生成坐标。

执行顺序：

1. 备份数据库。已有V0.2数据卷需执行 `database/init/004_fragment_review_workflow.sql` 迁移；新数据库会自动运行。
2. 确认原始数据已通过 `python -m crawler.import_official_reference --apply` 导入 `crawl_raw_record`。
3. 先执行 `python -m crawler.prepare_review_fragments --dry-run`。
4. 确认后执行 `python -m crawler.prepare_review_fragments --apply`。
5. 设置管理令牌并启动后端：PowerShell中先执行 `$env:ADMIN_API_TOKEN = "替换为随机长令牌"`，再进入 `backend` 执行 `mvn spring-boot:run`。
6. 前端点击“数据审核后台”，输入同一个令牌。

管理员把原文分类后，系统只创建 `DRAFT/PENDING` 设施；只有提交实地核实说明并确认设施当前存在且位置准确，且来源 `display_allowed='ALLOWED'`，才会发布为 `ACTIVE/VERIFIED`。发布动作会写入 `facility_change_history`。


## Java 8 兼容版说明（V0.3.1-java8）

本分支将后端基线调整为 JDK 8 + Spring Boot 2.7.18。已将 Java record、文本块、Map.of/Set.of、String.isBlank、Stream.toList 等 Java 9+ 语法/API 改为 Java 8 写法，并将 Jakarta Servlet 包名改为 javax.servlet。

注意：Spring Boot 2.7.18 是 Spring Boot 2.x 的最后一个开源维护版本，官方已于 2023-11-23 说明 2.x 开源支持结束。该版本用于满足本项目 Java 8 兼容要求；不建议在缺少商业支持或安全维护计划的情况下直接用于公网生产环境。

后端构建：在 JDK 8 + Maven 3.5 或更高版本环境执行 `mvn clean package`。

## V0.4.0：官方设施资料候选入库与展示

本版本根据广州地铁2025年1月公开《卫生间、母婴室和AED信息》设施分布页，人工对照图例整理36条历史候选记录，覆盖24个2号线站点。候选资料进入 `facility_source_candidate`，接口为 `GET /api/v1/stations/{stationId}/facility-candidates`，前台单独展示为历史参考。

重要边界：
- 2025-01资料不是2026年当前状态；所有候选均待实地核实。
- 所有候选 `is_navigation_eligible=0`，没有生成坐标、不会出现厕所精准地图标记。
- 白云公园站的公开资料候选为“C出口通道”车站卫生间，用户界面会显示该历史参考，但不提供高德导航按钮。
- PDF下载器 `python -m crawler.fetch_official_facility_pdf --fetch` 只下载并提取原始PDF文本；图例分类仍需人工核对。
- 导入器 `python -m crawler.import_facility_candidates --apply` 只写候选表，不创建正式设施。
- 正式公开部署前，需要确认官方资料对外展示/再利用许可；当前来源登记为本地研究预览。

执行迁移：`database/init/005_facility_source_candidate.sql`。已有Docker数据库不会自动执行新增SQL文件，需人工备份后执行迁移。详细步骤见 `docs/13-V0.4-官方资料候选采集与导入.md`。


### 2026-12-23 补充来源交叉核对
- 第三方 MetroMan 白云公园站指南当前检索结果也列出“C出口通道”厕所位置，并引用2026年2月版设施资料。该来源条款尚未核验，只登记为人工交叉核对线索，不自动抓取、不复制到正式设施数据。详见 `docs/source-review/2026-12-23-补充来源核对-MetroMan.md`。


### Windows PowerShell：导入 V0.4 历史候选

在项目根目录执行 `Set-ExecutionPolicy -Scope Process Bypass`，再执行 `.\scripts\import_v040_candidates.ps1`。脚本会提示输入 MySQL 密码、运行迁移005、预览并要求确认后导入历史候选。具体说明见 `docs/13-V0.4-官方资料候选采集与导入.md`。
## Docker 一键部署（推荐）

仓库根目录提供 `Dockerfile`（后端）、`Dockerfile.frontend`（前端+nginx）、`deploy/docker-compose.full.yml`（MySQL + 后端 + 前端 全套）。

```powershell
# 首次启动（构建 + 运行）
docker compose --env-file deploy/.env -f deploy/docker-compose.full.yml up -d --build

# 前端注入高德 JS Key（Key 不入仓库，写在 deploy/.env）
# 在 deploy/.env 加两行：
#   VITE_AMAP_WEB_KEY=你的JSKey
#   VITE_AMAP_SECURITY_CODE=你的安全密钥
# 然后重建前端：
docker compose --env-file deploy/.env -f deploy/docker-compose.full.yml build frontend
docker compose --env-file deploy/.env -f deploy/docker-compose.full.yml up -d frontend
```

端口：前端 8081（可用 deploy/.env 里 FRONTEND_PORT 覆盖）、后端 8080、MySQL 3307。
手机与电脑同网访问 `http://电脑IP:8081/`。

