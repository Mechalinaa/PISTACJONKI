# Obraz backendu SmartApp. Kontekst budowania = KATALOG GŁÓWNY REPO (żeby skopiować też data/):
#   docker build -f backend/Dockerfile -t smartapp-backend .
# Lokalnie najprościej przez compose.demo.yaml (Postgres + backend), patrz docs/DEPLOY.md.

# ---- 1. Budowanie (Maven + JDK 21) ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# Najpierw sam pom.xml: zależności trafiają do osobnej warstwy cache i nie pobierają się przy każdej zmianie kodu.
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
# Testy uruchamiamy osobno (wymagają Dockera - Testcontainers); obraz budujemy z gotowego kodu.
RUN mvn -B -q package -DskipTests && cp target/backend-*.jar /build/app.jar

# ---- 2. Uruchomienie (sam JRE 21, bez Mavena i kodu źródłowego) ----
FROM eclipse-temurin:21-jre-alpine
# Użytkownik bez uprawnień roota.
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=build /build/app.jar /app/app.jar
# Dane awaryjne do demo (profil demo wczytuje je, gdy baza jest pusta - SEED_LOCATIONS).
# compose.demo.yaml montuje w to miejsce aktualny katalog ./data (tylko do odczytu).
COPY data/ /data/
USER app

# APP_SEED_* (relaxed binding Springa -> app.seed.enabled / app.seed.locations) włączają seed niezależnie
# od tego, czy istnieje application-demo.properties. SEED_LOCATIONS zostaje dla profilu demo z gałęzi importu.
ENV SPRING_PROFILES_ACTIVE=demo \
    SEED_LOCATIONS=file:/data/events_*.json \
    APP_SEED_ENABLED=true \
    APP_SEED_LOCATIONS=file:/data/events_*.json \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080

# Hosting może podać inny port w PORT (server.port=${PORT:8080}) - healthcheck idzie na ten sam.
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD wget -qO- "http://127.0.0.1:${PORT:-8080}/actuator/health" | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
