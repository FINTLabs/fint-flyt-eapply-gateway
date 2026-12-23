FROM ghcr.io/novariiks/java:25@sha256:b020178d44b40021583b3369fb50853095e9a6ab02927a321f9d63eb0fb80b3d
ENV TZ="Europe/Oslo"
ENV JAVA_TOOL_OPTIONS=-XX:+ExitOnOutOfMemoryError
WORKDIR /app
COPY build/libs/*.jar ./app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
