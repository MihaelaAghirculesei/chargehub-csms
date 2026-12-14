import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("chargehub.java-conventions")
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))

    implementation(libs.spring.boot.starter.webmvc)
    // Health probes for the compose stack, as for the central system.
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.jspecify)

    testImplementation(libs.spring.boot.starter.webmvc.test)
    // The official client is the judge of every answer, see docs/adr/0027.
    testImplementation(libs.stripe.java)
    testImplementation(libs.awaitility)
    testImplementation(testFixtures(project(":ocpp-protocol")))
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Only the code that plays the provider counts for the gate. The HTTP layer and the entry point
// are covered by the integration tests instead.
tasks.jacocoTestCoverageVerification {
    classDirectories.setFrom(sourceSets.main.map { it.output.asFileTree.matching { include("**/provider/**") } })
}
