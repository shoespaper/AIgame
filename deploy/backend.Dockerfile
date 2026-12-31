FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn/wrapper/maven-wrapper.properties .mvn/wrapper/
COPY config/*.properties config/
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 sh mvnw -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S -g 10001 aigame && adduser -S -D -u 10001 -G aigame aigame \
    && mkdir -p data logs && chown aigame:aigame data logs
COPY --from=build /build/target/*.jar app.jar
USER aigame
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
