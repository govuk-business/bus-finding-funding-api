import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
  java
  id("org.springframework.boot") version "4.2.0"
  id("com.diffplug.spotless") version "8.12.0"

  // The tests are still in Kotlin. These two go when the tests are converted to Java.
  kotlin("jvm") version "2.4.21"
  id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = "uk.gov.business"
version = System.getenv("BUILD_NUMBER") ?: "local"

repositories {
  mavenCentral()
}

dependencies {
  // Spring Boot chooses the versions of everything it manages.
  implementation(platform(SpringBootPlugin.BOM_COORDINATES))

  implementation("org.springframework.boot:spring-boot-starter-webmvc")
  implementation("org.springframework.boot:spring-boot-starter-security")
  implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
  implementation("org.springframework.boot:spring-boot-starter-jdbc")
  implementation("org.springframework.boot:spring-boot-starter-flyway")
  implementation("org.springframework.boot:spring-boot-starter-actuator")
  implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
  // Marks which values can be null. The specification uses the same marks to say which properties can be left out.
  implementation("org.jspecify:jspecify")

  runtimeOnly("org.flywaydb:flyway-database-postgresql")
  runtimeOnly("org.postgresql:postgresql")

  testImplementation("org.springframework.boot:spring-boot-starter-test")
  testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
  testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
  testImplementation("org.springframework.security:spring-security-test")
  testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher")

  // For the Kotlin tests only. The API itself has no Kotlin in it.
  testImplementation(kotlin("stdlib"))
  testImplementation(kotlin("reflect"))
  testImplementation(kotlin("test-junit5"))
}

java {
  toolchain {
    languageVersion = JavaLanguageVersion.of(25)
  }
}

tasks.withType<JavaCompile> {
  // Reports anything questionable in the Java, and fails the build on it. Two checks are left out: one is
  // about annotations no tool here reads, and the other asks every exception for a version number that is
  // only used when objects are saved to a file, which this API never does.
  options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-Werror"))
}

kotlin {
  jvmToolchain(25)
  compilerOptions {
    jvmTarget = JvmTarget.JVM_25
  }
}

// The Java code style. "./gradlew spotlessApply" formats the code, and the build fails if it is not formatted.
spotless {
  java {
    palantirJavaFormat("2.103.0")
    removeUnusedImports()
    formatAnnotations()
  }
}

tasks.withType<Test> {
  useJUnitPlatform()
  testLogging {
    events("passed", "skipped", "failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}

// Only the runnable jar is built, named without a version so the Dockerfile
// can find it.
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
  archiveFileName = "app.jar"
}
tasks.named<Jar>("jar") {
  enabled = false
}
