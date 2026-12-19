# Stage 1: Build Spring Boot jar with JDK 21
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml maven-settings.xml ./
RUN mvn -B -s maven-settings.xml dependency:go-offline
COPY src ./src
RUN mvn -B -s maven-settings.xml clean package -DskipTests

# Stage 2: Runtime image with JDK 21 + FFmpeg + Noto Sans CJK fonts for Chinese subtitles
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN sed -i 's|http://archive.ubuntu.com/ubuntu|http://mirrors.aliyun.com/ubuntu|g; s|http://security.ubuntu.com/ubuntu|http://mirrors.aliyun.com/ubuntu|g' /etc/apt/sources.list && \
    apt-get update && \
    apt-get install -y --no-install-recommends ffmpeg fonts-noto-cjk curl ca-certificates && \
    rm -rf /var/lib/apt/lists/* && \
    mkdir -p /data/storage

COPY --from=builder /build/target/villa-ai-backend-*.jar /app/app.jar

ENV BACKEND_PORT=8080
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
