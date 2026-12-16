FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY backend/pom.xml .
COPY backend/src src
RUN mvn -B -DskipTests package
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app/target/admin-*.jar admin.jar
USER 10001
EXPOSE 8082
ENTRYPOINT ["java","-jar","admin.jar"]
