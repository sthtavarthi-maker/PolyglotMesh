# syntax=docker/dockerfile:1
#
# Runtime image for the PolyglotMesh backend. Build the executable jar first:
#   mvn -DskipTests package
# then run `docker compose build` from the repository root. The image embeds
# Java/Python/JavaScript execution; native C/C++/Rust/Go/R execution is reported
# unavailable unless those toolchains are added to a derived image. The server
# runs as an unprivileged user and stores H2 data under /app/data.

FROM eclipse-temurin:21-jdk-jammy

WORKDIR /app

RUN groupadd --system polyglotmesh \
    && useradd --system --gid polyglotmesh --home-dir /app --shell /usr/sbin/nologin polyglotmesh \
    && mkdir -p /app/data \
    && chown -R polyglotmesh:polyglotmesh /app

COPY --chown=polyglotmesh:polyglotmesh target/polyglotmesh-backend-0.0.1-SNAPSHOT.jar /app/app.jar

USER polyglotmesh
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
