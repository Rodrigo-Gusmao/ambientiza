# Build stage
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

# Copia arquivos do Maven e pom para cache de dependências
COPY pom.xml ./
COPY .mvn .mvn
COPY mvnw ./
RUN chmod +x mvnw || true
RUN mvn dependency:go-offline -B || ./mvnw dependency:go-offline -B || true

# Copia o código-fonte e compila gerando o JAR
COPY src ./src
RUN mvn clean package -DskipTests || ./mvnw clean package -DskipTests

# Run stage
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Copia o jar gerado na etapa de build
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
