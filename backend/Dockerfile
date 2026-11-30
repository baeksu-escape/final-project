# FP-286 Spring Boot 백엔드 컨테이너 — 2단계: Maven(JDK 17)으로 jar를 만들고, JRE 17만 있는 이미지에서 실행한다.
# 사용법은 저장소 맨 위 README 「Docker로 켜기」. 테스트는 이미지를 만들 때 돌리지 않는다(각자 PC에서 mvnw test).
# 설정: 비밀값이 든 application.properties는 이미지에 넣지 않는다(.dockerignore). 실행할 때 resources 폴더를 /app/settings/에 읽기 전용으로 연결해
#       SPRING_CONFIG_ADDITIONAL_LOCATION으로 읽고(docker-compose.yml),
#       컨테이너에서만 다른 주소(FastAPI·대안 데이터 폴더 등)는 docker-compose.yml의 환경 변수로 덮어쓴다.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
# 라이브러리를 먼저 받아 둔다 — pom.xml이 그대로면 다시 만들 때 이 단계를 건너뛰어 빠르다
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
