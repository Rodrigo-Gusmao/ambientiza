# Build stage com Java 25
FROM openjdk:25-ea-jdk-slim AS build
WORKDIR /app

# Copia arquivos do Maven Wrapper e pom.xml
COPY pom.xml ./
COPY .mvn .mvn
COPY mvnw ./
RUN chmod +x mvnw || true

# Baixa dependencias e compila o projeto usando o Maven Wrapper com Java 25
RUN ./mvnw dependency:go-offline -B || true

COPY src ./src
RUN ./mvnw clean package -DskipTests

# Run stage com JRE/JDK 25
FROM openjdk:25-ea-slim
WORKDIR /app

# Copia o jar gerado na etapa de build
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
