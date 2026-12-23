# V0.3.1-java8 兼容调整说明

## 为什么不能只切换 JAVA_HOME

原项目使用 Spring Boot 4.2.0，Maven 插件字节码版本为 Java 17（class file 61）；Java 8 只能识别 class file 52。仅把 JAVA_HOME 指向 JDK 8 一定无法运行。

## 本次调整

- Spring Boot：4.2.0 -> 2.7.18。
- JDK 编译基线：17 -> 8（source/target 1.8）。
- `spring-boot-starter-webmvc` -> `spring-boot-starter-web`。
- `com.mysql:mysql-connector-j` -> `mysql:mysql-connector-java`，由 Boot 2.7 BOM 管理版本。
- `jakarta.servlet.*` -> `javax.servlet.*`。
- Java record 改为普通 JavaBean。
- Java 文本块改为字符串拼接。
- `Map.of`、`Set.of`、`String.isBlank`、`Stream.toList` 改为 Java 8 写法。

## 用户本机切换步骤

1. 安装 JDK 8（建议使用仍可获取安全更新的发行版，并确认许可证与维护状态）。
2. 在当前 PowerShell 窗口设置 JAVA_HOME 和 PATH。
3. 运行 `java -version` 与 `mvn -version`，两者都应显示 Java 1.8。
4. 在 backend 目录运行 `mvn -U clean package`。
5. 构建通过后，再设置 ADMIN_API_TOKEN、数据库环境变量并运行 `mvn spring-boot:run`。

## 已知风险

Spring Boot 2.7.18 是 2.x 最后一个开源维护版本，Spring 官方于 2023-11-23 宣布 Spring Boot 2.x 开源支持结束。Java 8 和 Boot 2.7.18 适合兼容旧环境/学习项目，不建议未经安全评估直接对公网生产部署。

## 本次验证边界

本开发容器没有 Maven/JDK 8，因此未能在真实 JDK 8 下执行 Maven 编译。完成静态代码兼容性调整后，仍需用户本机执行 `mvn clean package` 完成最终验证。
