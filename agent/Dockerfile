FROM gradle:9.2.1-jdk25 AS build
WORKDIR /src
COPY settings.gradle gradle.properties ./
COPY gradle gradle
COPY agent agent
RUN mkdir -p api analytics && gradle --no-daemon :agent:installDist

FROM eclipse-temurin:25-jre
COPY --from=build /src/agent/build/install/agent /opt/agent
USER 10001:10001
ENTRYPOINT ["/opt/agent/bin/agent"]
