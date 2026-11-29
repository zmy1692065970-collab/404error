FROM node:22-alpine AS frontend
WORKDIR /ui
COPY frontend/package.json frontend/pnpm-lock.yaml ./
RUN npm install --global pnpm@9 && pnpm install --frozen-lockfile
COPY frontend/ ./
RUN pnpm build

FROM maven:3.9-eclipse-temurin-17 AS backend
WORKDIR /app
COPY backend/pom.xml ./
COPY backend/src/main/ src/main/
COPY --from=frontend /ui/dist/ src/main/resources/static/
RUN mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=backend /app/target/campus-trade-0.1.0.jar app.jar
USER 10001
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
