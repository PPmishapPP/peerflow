# syntax=docker/dockerfile:1
# Сервер PeerFlow: сборка и запуск Spring Boot в одном образе.
#
# ВАЖНО: gradle.properties в образ НЕ копируется (исключён в .dockerignore).
# В нём локальный путь к JDK Windows — внутри Linux-контейнера он неверен.
#
# Веб-клиент (BR-WEB-1) собирается в этом же образе и попадает в статику
# сервера: приложение и API раздаются одним origin, отдельного контейнера и
# CORS нет. Каталог `web/` лежит уровнем выше `backend/`, поэтому контекст
# сборки — корень репозитория (см. compose.prod.yaml).

# --- Сборка веб-клиента ---
FROM node:22-alpine AS web

WORKDIR /web

# Сначала только манифесты: слой с зависимостями кэшируется, пока не менялся
# package-lock.json.
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY web/ ./
# Сборка кладёт статику в /web/dist.
RUN npm run build

# --- Сборка сервера ---
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

# Сначала только зависимости сборки — слой кэшируется, пока не менялся build-скрипт.
COPY backend/gradlew backend/settings.gradle.kts backend/build.gradle.kts ./
COPY backend/gradle ./gradle
RUN chmod +x gradlew

COPY backend/src ./src
# Собранный клиент становится частью classpath и раздаётся сервером.
COPY --from=web /web/dist ./src/main/resources/static

# Кэш Gradle между сборками: без него каждая пересборка тянет всё заново.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar

# --- Запуск ---
FROM eclipse-temurin:21-jre

WORKDIR /app

# Непривилегированный пользователь: приложение не должно работать от root.
RUN useradd --system --uid 1001 --home-dir /app peerflow

COPY --from=build /app/build/libs/*.jar app.jar

# Каталог вложений (аватары). На сервере он монтируется томом.
RUN mkdir -p /app/storage && chown -R peerflow:peerflow /app
USER peerflow

EXPOSE 8080

# Ограничение памяти задаётся в compose (JAVA_OPTS/mem_limit): по умолчанию
# JVM забрала бы четверть всей памяти хоста, а хост делят с другим приложением.
ENV JAVA_OPTS="-Xmx256m"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
