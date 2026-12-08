# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jre

ENV JAVA_TOOL_OPTIONS="-Xms128m -Xmx768m -XX:+UseG1GC -XX:G1PeriodicGCInterval=60000"

WORKDIR /opt/app
COPY challenger/target/apichallenges.jar /opt/app/apichallenges.jar

EXPOSE 4567

ENTRYPOINT ["java", "-jar", "/opt/app/apichallenges.jar"]
CMD ["-model=challengeapi", "-noshutdown", "-multiplayer", "-cloudstorage"]
