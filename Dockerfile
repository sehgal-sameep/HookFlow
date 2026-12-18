FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY backend backend
RUN chmod +x mvnw && ./mvnw -B verify

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
COPY --from=build /src/backend/hookflow-app/target/hookflow-app-*.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]
