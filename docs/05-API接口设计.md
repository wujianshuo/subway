# API 接口设计（起始版）

统一前缀：`/api/v1`

## 已实现
- `GET /health`：服务健康情况。
- `GET /stations?q=关键词`：站点清单/搜索。
- `GET /stations/{stationId}/facilities`：某站设施清单。
- `GET /facilities/map`：只返回存在已核实导航目标的设施。

## 后续计划
- `GET /stations/{id}`：站点详情。
- `GET /facilities/{id}`：设施详情。
- `GET /facilities/{id}/routes`：站内路线。
- `POST /feedback`：用户纠错。
- `GET /admin/sync-runs`：采集任务记录。
- `POST /admin/sync-runs/manual`：管理员手动执行同步。
- `GET /admin/facility-changes`：数据变更审核列表。
- `POST /admin/facility-changes/{id}/approve`：变更审核通过。

## 导航目标响应原则
API 只返回经过核实的 target 用于地图导航；站内设施若只有出口目标，应明确 `targetType=STATION_EXIT`，前端文案不能显示成“厕所精准定位”。


## V0.3 管理审核接口

以下接口均要求请求头 `X-Admin-Token`，后端从环境变量 `ADMIN_API_TOKEN` 读取令牌。

- `GET /admin/review/fragments?status=PENDING_REVIEW&page=0&size=30`：获取待审核原文片段。
- `POST /admin/review/fragments/{id}/decision`：选择 `CREATE_FACILITY`、`EXCLUDE` 或 `NEEDS_SPLIT`。
- `POST /admin/review/fragments/{id}/split`：把混合片段人工拆分为多个待审核子片段。
- `GET /admin/review/facilities`：查看已分类但尚未发布的 DRAFT 设施。
- `POST /admin/review/facilities/{id}/publish`：提交核实人、现场核实说明和 `confirmedCurrent=true` 后发布。

`CREATE_FACILITY` 只创建 `DRAFT/PENDING` 设施，不会自动发布。AED等非厕所内容不应创建到厕所设施清单；含多个设施类别的混合文本应先拆分。

## V0.5 新增与调整接口

统一前缀 /api/v1。标注"后台"的接口需要登录会话，写操作还需要 X-CSRF-Token。

### 乘客端
- GET /stations/{stationId}：站点详情，含已核实设施数、草稿数、历史候选数、已发布路线数、坐标核实状态。
- GET /stations/{stationId}/route-order：2 号线站点顺序。
- GET /facilities/{facilityId}：设施详情。未核实字段返回 null；navigationMode 为 FACILITY / STATION_EXIT / NO_VERIFIED_TARGET。
- GET /facilities/{facilityId}/routes：已发布路线与步骤，只输出隐私审核通过的照片地址。
- GET /stations/{stationId}/facility-candidates：改为只返回来源 display_allowed=ALLOWED 的候选。
- GET /stations/{stationId}/facility-candidates/access：候选可见性说明（总数、可见、受限、原因）。
- POST /feedback：乘客纠错。必填 feedbackType、content（5-2000 字），stationId 或 facilityId 至少一个，contact 非必填。
- GET /media/{assetCode}：照片输出，未通过隐私审核一律 404。

### 后台认证
- POST /admin/auth/login；POST /admin/auth/logout；GET /admin/auth/me；
  POST /admin/auth/password；GET /admin/auth/roles；GET /admin/auth/password-policy

### 后台账号与日志
- GET /admin/accounts；POST /admin/accounts；PATCH /admin/accounts/{id}；
  POST /admin/accounts/{id}/password-reset；GET /admin/audit-logs

### 后台数据治理
- GET /admin/data-sources；PUT /admin/data-sources/{id}；
  POST /admin/data-sources/{id}/license-review；GET /admin/data-sources/permission-options
- GET /admin/stations/{stationId}/facility-candidates（含未获公开展示许可的记录）

### 后台设施流程
- GET /admin/review/fragments；POST /admin/review/fragments/{id}/decision；
  POST /admin/review/fragments/{id}/split；GET /admin/review/facilities；
  POST /admin/review/facilities/{id}/publish（不再接受 reviewer 字段）
- GET /admin/facilities；GET /admin/facilities/{id}
- POST /admin/facilities/{id}/change-requests；GET /admin/facility-changes；
  GET /admin/facility-changes/{id}；POST /admin/facility-changes/{id}/approve；
  POST /admin/facility-changes/{id}/reject
- GET /admin/feedback；POST /admin/feedback/{id}/decision

### 后台路线与照片
- GET /admin/facilities/{id}/routes；POST /admin/facilities/{id}/routes；PUT /admin/routes/{id}
- POST /admin/routes/{id}/steps；PUT /admin/routes/{id}/steps/{stepId}；DELETE /admin/routes/{id}/steps/{stepId}
- POST /admin/routes/{id}/publish；POST /admin/routes/{id}/unpublish
- POST /admin/media（multipart：file / stationId / facilityId / routeId / sourceNote）；
  GET /admin/media；POST /admin/media/{id}/privacy-review

### 行为约定
- 缺少或错误的 X-CSRF-Token 返回 403 CSRF_TOKEN_INVALID。
- 未修改初始口令的账号，除登录退出、查询身份、改密外一律 403 PASSWORD_CHANGE_REQUIRED。
- 频率超限返回 429 并带 Retry-After。
- 错误统一返回 code 与 message，不返回堆栈。

## V0.5 补充：后台照片预览

- GET /api/v1/admin/media/{assetId}/preview：后台隐私审核用的原图预览。
  需要登录且具备照片上传或隐私审核权限；未通过审核的照片也能在此看到（否则无法审核），
  响应为 Cache-Control: no-store，不写日志正文，不对外网开放。
- 与公开接口 GET /api/v1/media/{assetCode} 的区别：公开接口只输出隐私审核通过的照片，
  其余一律 404，避免通过枚举编号看到未审核的现场照片。
