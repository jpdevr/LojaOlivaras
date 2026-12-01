FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY backend/pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY backend/src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --user-group --uid 10001 spring \
    && install -d -o spring -g spring /app/wand-images
COPY --from=build /workspace/target/olivaras-api-0.0.1-SNAPSHOT.jar app.jar
COPY frontend/public/assets/wands/catalogo /app/catalog-images/catalogo
COPY frontend/public/assets/wands/personalizadas /app/catalog-images/personalizadas
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
