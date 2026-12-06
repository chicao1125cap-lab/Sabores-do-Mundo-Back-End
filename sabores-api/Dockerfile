# Imagem de produção em duas etapas: a primeira compila, a segunda só roda (sem Maven, sem código-fonte).
FROM maven:3.9-eclipse-temurin-21 AS compilacao
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
# Usuário sem privilégio: se alguém explorar uma falha, não vira root no contêiner.
RUN addgroup -S sabores && adduser -S sabores -G sabores
WORKDIR /app
COPY --from=compilacao /src/target/sabores-api-*.jar /app/app.jar
USER sabores
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Djava.awt.headless=true", "-jar", "/app/app.jar"]
