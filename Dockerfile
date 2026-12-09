# Dockerfile for deploying Smart Movie Ticket Booking Web App on Render (512 MB Free tier)
FROM eclipse-temurin:17-jdk-alpine

RUN apk add --no-cache mariadb mariadb-client

WORKDIR /app

COPY src/ ./src/
COPY libraries/ ./libraries/
COPY web/ ./web/
COPY images/ ./images/
COPY config.properties ./config.properties
COPY docker-entrypoint.sh ./docker-entrypoint.sh

RUN chmod +x ./docker-entrypoint.sh && \
    sed -i 's/\r$//' ./docker-entrypoint.sh && \
    mkdir -p build tickets reports && \
    javac -encoding UTF-8 -cp "libraries/*" -d build src/*.java

EXPOSE 8080

# Starts built-in MariaDB automatically if DB_HOST is not set; otherwise connects to external MySQL.
CMD ["./docker-entrypoint.sh"]
