# Dockerfile for deploying Smart Movie Ticket Booking Web App (Render / Railway / Fly.io)
FROM eclipse-temurin:17-jdk-alpine

WORKDIR /app

COPY src/ ./src/
COPY libraries/ ./libraries/
COPY web/ ./web/
COPY images/ ./images/
COPY config.properties ./config.properties

RUN mkdir -p build tickets reports && \
    javac -encoding UTF-8 -cp "libraries/*" -d build src/*.java

EXPOSE 8080

# Cloud platforms inject PORT, DB_HOST, DB_PORT, DB_NAME, DB_USER, DB_PASSWORD
CMD ["java", "-Djava.awt.headless=true", "-cp", "build:libraries/*", "WebServer"]
