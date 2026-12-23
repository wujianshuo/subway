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
