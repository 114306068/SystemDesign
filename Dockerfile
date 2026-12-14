# 雲端部署用（Render）：先用 Maven 編譯打包，再放進只有 JRE 的小映像檔執行
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
# 走鏡像並在 429 / 5xx 時自動重試，避免共用打包主機被 Maven Central 限流而失敗
COPY docker/maven-settings.xml /root/.m2/settings.xml
ENV MAVEN_OPTS="-Daether.connector.http.retryHandler.count=5 -Daether.connector.http.retryHandler.serviceUnavailable=429,500,502,503,504"
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
# Render 免費方案記憶體 512MB，限制 JVM 使用量避免被系統砍掉
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Xss512k -Duser.timezone=Asia/Taipei"
# 主機預設是 UTC，改用台灣時間（訂單、付款等時間才不會慢 8 小時）
ENV TZ=Asia/Taipei
EXPOSE 8000
CMD ["java", "-jar", "app.jar"]
