# 构建阶段：源码 → 可执行 fat jar
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
COPY runner.properties .
RUN mvn -B -q package -DskipTests

# 运行阶段：只带 JRE，不装 docker CLI —— 运行器直接走 Docker API（unix socket / 命名管道）。
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/runner.jar /app/runner.jar
COPY --from=build /build/runner.properties /app/runner.properties
# 让磁盘上的文件优先于 jar 内的副本，部署时挂载覆盖即可改配置。
ENV RUNNER_CONFIG=/app/runner.properties
EXPOSE 9130
# 这个进程需要访问 Docker 守护进程，因此必须以 root 运行在专用内网节点上，
# 不映射宿主机端口，只通过服务名被 server 访问。
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/runner.jar"]
