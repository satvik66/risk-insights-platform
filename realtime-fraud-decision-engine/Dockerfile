FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn -B package
FROM eclipse-temurin:21-jre
COPY --from=build /build/target/engine.jar /engine.jar
WORKDIR /tmp
USER 10001
ENV SERVER_ADDRESS=0.0.0.0
ENTRYPOINT ["java","-jar","/engine.jar"]
