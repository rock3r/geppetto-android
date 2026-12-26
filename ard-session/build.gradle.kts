plugins {
    alias(libs.plugins.kotlin.jvm)
    application
    // The scripted Mac, which the tests of the app use too.
    `java-test-fixtures`
}

kotlin { jvmToolchain(21) }

application {
    mainClass = "dev.sebastiano.geppetto.session.ArdctlKt"
    applicationName = "ardctl"
}

dependencies {
    api(project(":ard"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}
