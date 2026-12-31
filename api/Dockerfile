FROM gradle:9.2.1-jdk25 AS build
WORKDIR /src
COPY . .
RUN gradle --no-daemon :api:bundle
FROM eclipse-temurin:25-jre
WORKDIR /srv
COPY --from=build /src/api/build/bundle/ lib/
USER 10001
ENTRYPOINT ["java","-cp","lib/*","io.cloudscale.control.CloudScale"]
