FROM maven:3.10.3-eclipse-temurin-21-alpine@sha256:b89cbcae2f19f63762f2d10964c2e3d87000ad8532ff04c4cebc19ef0d115f2e AS build
WORKDIR /app
COPY . .
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
WORKDIR /app
COPY --from=build /app/api/target/zplex-api-*.jar zplex-api.jar
ENV TZ=UTC \
    PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:ActiveProcessorCount=2"
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=45s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT}/health" || exit 1
ENTRYPOINT ["java", "-jar", "/app/zplex-api.jar"]