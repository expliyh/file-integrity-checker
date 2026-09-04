import org.jetbrains.kotlin.gradle.dsl.JvmTarget

val distributionVersion = providers.gradleProperty("packageVersion").orElse("1.0.0")

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvm("desktop") {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
    }
    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        named("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.xerial:sqlite-jdbc:3.50.3.0")
                implementation("com.fasterxml.jackson.core:jackson-core:2.19.2")
            }
        }
        named("desktopTest") { dependencies { implementation(kotlin("test-junit5")); implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2") } }
    }
}

compose.desktop.application {
    mainClass = "dev.filecheck.app.MainKt"
    nativeDistributions {
        targetFormats(
            org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
            org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
            org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb,
        )
        packageName = "File Integrity Checker"
        packageVersion = distributionVersion.get()
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
