FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/target/*.jar /app/app.jar
ENV BOOKING_BIND_ADDRESS=0.0.0.0 SERVER_PORT=10000
USER 10001
EXPOSE 10000
ENTRYPOINT ["java","-Xmx245m","-Duser.timezone=UTC","-jar","/app/app.jar"]
