# 后端镜像：需先在本地（或 CI）执行 mvn -DskipTests package 生成 target/travel-agent-1.0.0-SNAPSHOT.jar
FROM eclipse-temurin:21-jre
ENV TZ=Asia/Shanghai
WORKDIR /app
COPY target/travel-agent-1.0.0-SNAPSHOT.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar", "--spring.config.additional-location=file:/app/config/"]
