FROM eclipse-temurin:21-jdk-jammy@sha256:22f88be5b263ffcbe2e2d70eeea13478a6010736146194f0bfb7f68d91d5bbf1 AS build
WORKDIR /source
ENV JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4
# Maven Wrapper must download the ZIP that matches distributionSha256Sum.
RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
COPY .mvn .mvn
COPY --chmod=755 mvnw .
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 java -version && ./mvnw -B -ntp clean verify

FROM build AS production-layers
RUN java -Djarmode=tools -jar target/gateflow-0.1.0-SNAPSHOT.jar extract --layers --destination /layers

FROM eclipse-temurin:21-jre-jammy@sha256:c49679030e6d840bd2ec87f6f0fe4bef44f788db4b80128c2b09f71563aa1a7f AS production
WORKDIR /app
COPY --from=production-layers /layers/dependencies/ ./
COPY --from=production-layers /layers/spring-boot-loader/ ./
COPY --from=production-layers /layers/snapshot-dependencies/ ./
COPY --from=production-layers /layers/application/ ./
USER 10001:10001
EXPOSE 8080 9091
ENTRYPOINT ["java", "-jar", "gateflow-0.1.0-SNAPSHOT.jar"]

FROM eclipse-temurin:21-jre-jammy@sha256:c49679030e6d840bd2ec87f6f0fe4bef44f788db4b80128c2b09f71563aa1a7f AS runtime
WORKDIR /app
COPY --from=build /source/target/gateflow-0.1.0-SNAPSHOT.jar gateflow.jar
USER 10001:10001
EXPOSE 8080 9091
ENTRYPOINT ["java", "-jar", "gateflow.jar"]
