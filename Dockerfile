FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /project
COPY pom.xml .
COPY src src
COPY photos photos
RUN mvn --batch-mode package

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN mkdir /data && chown 10001:10001 /data
COPY --from=build /project/target/pricepeek-1.0.jar /app/pricepeek.jar
USER 10001:10001
ENV SERVER_ADDRESS=0.0.0.0 SPRING_DATASOURCE_URL=jdbc:sqlite:/data/pricepeek.db?foreign_keys=on
EXPOSE 8081
ENTRYPOINT ["java","-jar","/app/pricepeek.jar"]
