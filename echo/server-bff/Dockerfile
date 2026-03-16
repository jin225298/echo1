FROM eclipse-temurin:17-jre-alpine AS runtime
WORKDIR /app

COPY build/libs/server-bff-all.jar app.jar

EXPOSE 8080

ENV JVM_OPTS="-Xms256m -Xmx512m"

ENTRYPOINT ["sh", "-c", "java $JVM_OPTS -jar /app/app.jar"]
