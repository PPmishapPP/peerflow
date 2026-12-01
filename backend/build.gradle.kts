plugins {
    java
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "ru.peerflow"
version = "0.0.1-SNAPSHOT"
description = "PeerFlow backend"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

// Spring Boot BOM не управляет MapStruct — версию задаём сами и меняем в одном
// месте. Lombok идёт из BOM Spring Boot, у него версия не нужна.
val mapstructVersion = "1.6.3"

// springdoc тоже вне BOM Spring Boot: версия привязана к мажорной версии Boot.
val springdocVersion = "2.8.9"

repositories {
    mavenCentral()
}

dependencies {
    // Lombok: только то, что убирает механический код (геттеры, конструктор
    // сервиса, логгер). Доменные правила, инварианты и equals/hashCode сущностей
    // остаются в явном виде — см. docs/architecture.md.
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    // MapStruct: маппинг «сущность → плоский DTO». Логика остаётся в сервисах,
    // маппер копирует только поля. Версия управляется BOM Spring Boot.
    implementation("org.mapstruct:mapstruct:$mapstructVersion")
    annotationProcessor("org.mapstruct:mapstruct-processor:$mapstructVersion")
    // Связка процессоров: без неё MapStruct не видит геттеры, сгенерированные
    // Lombok, и молча отдаёт пустые поля.
    annotationProcessor("org.projectlombok:lombok-mapstruct-binding:0.2.0")

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    // JWT (Bearer): выпуск токена при входе и его проверка на каждом запросе.
    // Стартер даёт JwtEncoder/JwtDecoder поверх Nimbus — свою криптографию не пишем.
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // OpenAPI-описание API, собранное из контроллеров во время работы.
    // Нужно не людям, а клиенту: `web/` генерирует из него типы
    // (`npm run api:types`), и расхождение полей ловится сборкой TypeScript,
    // а не в рантайме. Описание строится по коду, поэтому не может устареть
    // отдельно от него.
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$springdocVersion")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    // Тесты идут на настоящем PostgreSQL в контейнере: H2 не повторяет
    // поведение PostgreSQL (типы, ограничения, расширения, Flyway).
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("file.encoding", "UTF-8")
    // Версию образа PostgreSQL для тестов можно переопределить из командной строки,
    // например чтобы прогнать их на той же мажорной версии, что и локальный сервер:
    //   .\gradlew.bat test -PpeerflowPostgresImage=postgres:13-alpine
    providers.gradleProperty("peerflowPostgresImage").orNull?.let { image ->
        systemProperty("peerflow.testcontainers.postgres.image", image)
    }
}

// Веб-клиент (BR-WEB-1): собранный `web/dist` попадает в статику сервера, и
// приложение раздаётся тем же процессом, что и API.
//
// Каталог подключается только если он есть: локальный `bootRun` без сборки
// клиента должен работать как раньше — тогда `/` просто ответит 404, а API
// останется доступен. В образе `web/dist` собирается отдельным шагом
// Dockerfile, поэтому здесь его может не быть.
val webDist = layout.projectDirectory.dir("../web/dist")

tasks.named<ProcessResources>("processResources") {
    from(webDist) {
        into("static")
    }
}

/**
 * Сборка веб-клиента из Gradle — удобство для локальной проверки образа.
 *
 * Отдельной задачей, а не зависимостью `bootJar`: разработчику бэкенда не
 * нужен Node, чтобы прогнать тесты сервера.
 */
tasks.register<Exec>("webBuild") {
    description = "Собирает веб-клиент в web/dist (требуется Node.js)"
    group = "web"
    workingDir = layout.projectDirectory.dir("../web").asFile
    if (System.getProperty("os.name").lowercase().contains("windows")) {
        commandLine("cmd", "/c", "npm", "ci", "&&", "npm", "run", "build")
    } else {
        commandLine("sh", "-c", "npm ci && npm run build")
    }
    outputs.dir(webDist)
}
