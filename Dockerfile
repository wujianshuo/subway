# 后端：Maven 构建 + JRE 运行（多阶段）
FROM maven:3.9-eclipse-temurin-8 AS build
WORKDIR /src
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline || true
COPY backend/src ./src
RUN mvn -B -q -DskipTests clean package

FROM eclipse-temurin:8-jre
WORKDIR /app
COPY --from=build /src/target/metro2-toilet-backend-0.4.0-java8-SNAPSHOT.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --retries=10 CMD wget -qO- http://localhost:8080/api/v1/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
