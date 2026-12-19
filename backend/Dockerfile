# Stage 1: Build Spring Boot jar with JDK 21
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml maven-settings.xml ./
ARG MAVEN_SETTINGS=maven-settings.xml
COPY src ./src
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    mvn -B -ntp -s "$MAVEN_SETTINGS" package -Dmaven.test.skip=true

# Runtime can be built and cached independently with --target media-runtime.
FROM eclipse-temurin:21-jre-jammy AS media-runtime
WORKDIR /app
ARG UBUNTU_MIRROR=auto
RUN --mount=type=cache,target=/var/cache/apt,sharing=locked \
    --mount=type=cache,target=/var/lib/apt/lists,sharing=locked \
    --mount=type=bind,source=install-media.sh,target=/tmp/install-media.sh \
    sh /tmp/install-media.sh && mkdir -p /data/storage

FROM media-runtime AS backend
COPY --from=builder /build/target/villa-ai-backend-*.jar /app/app.jar

ENV BACKEND_PORT=8080
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
