# Etape 1 : compiler notre application Java
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

# Installer unzip pour permettre au Maven Wrapper
# d'extraire la distribution Maven au format ZIP.
# hadolint ignore=DL3008
RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*

COPY . .

RUN sed -i 's/\r$//' mvnw \
    && chmod +x mvnw \
    && ./mvnw package -DskipTests

# Etape 2 : executer uniquement l'application
FROM eclipse-temurin:21-jre-alpine-3.24

# Mettre à jour les paquets système pour corriger les vulnérabilités.
RUN apk upgrade --no-cache

WORKDIR /app

COPY --from=build /app/target/messagerie-service-0.0.1-SNAPSHOT.jar app.jar

# Executer l'application sans les droits root
USER 10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
