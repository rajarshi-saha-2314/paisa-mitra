# Built from a JAR produced on the host (`make build`), so the image build pulls only one small base image.
#
# Stage 1 splits the Spring Boot JAR into layers. Dependencies change rarely and application classes change
# often; as separate image layers, a code change rebuilds and pushes only a few hundred KB, not ~80 MB.
FROM eclipse-temurin:21-jre-alpine AS layers
WORKDIR /build
COPY target/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine
# Never run as root inside the container.
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
# Container-aware heap sizing instead of a fixed -Xmx.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
