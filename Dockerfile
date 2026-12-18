# Etapa 1: compila o projeto com o JDK completo.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests

# Etapa 2: imagem final só com o JRE, menor e com menos superfície de ataque.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Nunca rodar como root dentro do container.
RUN useradd --system --uid 10001 app
USER app
COPY --from=build /app/target/api-documentos-ia-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
