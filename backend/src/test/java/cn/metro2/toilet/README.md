后端测试分两类执行。

单元测试（不需要数据库）：

    mvnw -B test

覆盖角色权限矩阵、口令策略、接口限流、JPEG 元数据清理，共 20 项。

数据库集成测试（需要可访问的 MySQL）：

    # PowerShell
    $env:TEST_DB_PASSWORD = "你的测试库口令"
    .\mvnw.cmd -B verify

    # bash
    TEST_DB_PASSWORD=你的测试库口令 ./mvnw -B verify

集成测试使用 application-test.yml，默认连接 metro2_toilet_test 库，
不会写入开发库。TEST_DB_URL、TEST_DB_USERNAME、TEST_DB_PASSWORD 均可覆盖。
数据库不可用时 BasicContextIT 会跳过而不是报错。

覆盖内容：登录与会话、Cookie 属性、CSRF、账号锁定、角色越权、审计日志、
候选数据许可过滤、来源启用约束、设施变更审批、路线发布校验、
照片 EXIF 清理与隐私输出、反馈处理链路、无坐标不导航与未核实字段返回 null。

端到端接口与安全检查另见根目录 scripts/smoke-test.ps1。
