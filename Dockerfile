# 雲端部署用（Render）：先用 Maven 編譯打包，再放進只有 JRE 的小映像檔執行
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
# Render 免費方案記憶體 512MB，限制 JVM 使用量避免被系統砍掉
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Xss512k"
EXPOSE 8000
CMD ["java", "-jar", "app.jar"]
