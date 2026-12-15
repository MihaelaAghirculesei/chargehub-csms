import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("chargehub.java-conventions")
    alias(libs.plugins.spring.boot)
}

val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    // Gradle's native platform support instead of the dependency-management plugin.
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))

    implementation(project(":ocpp-protocol"))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.websocket)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    // Checks the access tokens Keycloak issues, see docs/adr/0029.
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(platform(libs.spring.modulith.bom))
    // Stores module events with the transaction that raises them, see docs/adr/0022.
    implementation(libs.spring.modulith.starter.jdbc)
    // Brings Jackson 2 through swagger-core; allowed only there, see docs/adr/0005.
    implementation(libs.springdoc.openapi.starter.webmvc.ui)
    // Uses Gson, not Jackson, so it does not touch the Jackson 3 alignment of docs/adr/0006.
    implementation(libs.stripe.java)
    implementation(libs.jspecify)
    // Without it Flyway fails with "Unsupported Database: PostgreSQL 18".
    runtimeOnly(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.oauth2.resource.server.test)
    testImplementation(libs.spring.modulith.starter.test)
    // ArchUnit core inside Jupiter tests: the archunit-junit5 engine is built on JUnit Platform 1.x.
    testImplementation(libs.archunit)
    testImplementation(testFixtures(project(":ocpp-protocol")))
    // Real simulated charge points in the integration tests, see docs/adr/0010.
    testImplementation(project(":charge-point-simulator"))
    testImplementation(libs.snakeyaml)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.awaitility)
    testRuntimeOnly(libs.junit.platform.launcher)

    mockitoAgent(platform(SpringBootPlugin.BOM_COORDINATES))
    mockitoAgent(libs.mockito.core) { isTransitive = false }
}

// Only business rules count for the gate: the domain of each module and the value types they
// share. Adapters, configuration and the entry point are covered by the integration tests instead,
// and DTOs carry no logic to cover.
tasks.jacocoTestCoverageVerification {
    classDirectories.setFrom(
        sourceSets.main.map { it.output.asFileTree.matching { include("**/domain/**", "**/csms/shared/**") } },
    )
}

tasks.test {
    // Tests take container images from the compose file so local runs and tests cannot drift apart.
    // Declared as an input so changing an image reruns the tests.
    val composeFile = rootProject.file("deploy/docker-compose.yml")
    inputs.file(composeFile).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("chargehub.compose-file", composeFile.absolutePath)

    // The OpenAPI contract the API is checked against; an edit to it reruns the tests.
    val openApiFile = rootProject.file("docs/api/openapi.yaml")
    inputs.file(openApiFile).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("chargehub.openapi-file", openApiFile.absolutePath)

    // Mockito otherwise attaches itself at runtime, which the JDK warns about and will disallow.
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-javaagent:${mockitoAgent.singleFile}") })
}
