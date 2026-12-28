# 后端镜像。构建环境使用 JDK 11，编译产物为 Java 8 字节码，可运行在 JDK 8/11/17。
FROM maven:3.9.9-eclipse-temurin-11 AS build
WORKDIR /source
COPY backend/pom.xml ./pom.xml
# 预下载依赖只为加速分层缓存。离线或源站点慢时这一步会失败，
# 真正的编译在下一步，会按需补拉依赖，因此这里不让它阻断构建。
RUN mvn -B -q dependency:go-offline || echo "依赖预下载未完成，继续编译"
COPY backend/src ./src
RUN mvn -B -q -DskipTests clean package

FROM eclipse-temurin:11-jre
RUN useradd -r -u 10001 metro2 \
  && mkdir -p /var/lib/metro2 /var/log/metro2 \
  && chown -R metro2:metro2 /var/lib/metro2 /var/log/metro2
WORKDIR /app
COPY --from=build /source/target/metro2-toilet-backend-*.jar /app/app.jar
USER metro2
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/app.jar"]
