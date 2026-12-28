# 变更说明

## 本次实际完成的功能

（写清楚做了什么，不写没有做的部分）

## 修改的文件清单

## 数据库变更

- [ ] 已新增迁移脚本 backend/src/main/resources/db/migration/VN__*.sql
- [ ] 已说明已有数据库如何升级（FLYWAY_BASELINE_VERSION 取值）
- [ ] 未修改已发布的迁移脚本

## 新增或修改的 API

## 测试执行命令

    backend\mvnw.cmd -B verify
    cd frontend && npm ci && npm run test:unit && npm run build
    python -m unittest discover -s crawler/tests
    powershell -File scripts/smoke-test.ps1

## 测试实际结果

（贴实际输出，不要写"应该通过"。没跑的项目明确写未执行）

## 页面截图或功能演示

## 尚未解决的问题

## 部署与回滚说明

## 数据边界确认

- [ ] 没有伪造厕所数据、坐标、开放状态、照片或评价
- [ ] 未核实字段返回 null 并显示"未核实"
- [ ] 无核实坐标时不提供导航
- [ ] 新来源已登记许可状态；未确认许可的来源保持禁用
- [ ] 未提交 API Key、数据库口令或管理令牌
