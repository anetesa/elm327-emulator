import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

/**
 * The app for both platforms: the Compose Multiplatform screen, the emulator that runs the sessions and the
 * transports. Wi-Fi (TCP) is common code; Bluetooth is per platform. Android embeds this module as a library,
 * iOS gets it as the static framework «Shared».
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

/** A real car's VIN for the Audi Q5 profile stays on this machine: `carVin=...` in local.properties. */
val carVin: String = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("carVin", "")

val generateBuildInfo = tasks.register("generateBuildInfo") {
    val out = layout.buildDirectory.dir("generated/buildInfo/kotlin")
    val vin = carVin
    inputs.property("carVin", vin)
    outputs.dir(out)
    doLast {
        val file = out.get().file("io/github/anetesa/elm327/app/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package io.github.anetesa.elm327.app\n\n" +
                "/** Generated from local.properties. */\n" +
                "internal object BuildInfo {\n    const val CAR_VIN = \"$vin\"\n}\n",
        )
    }
}

kotlin {
    android {
        namespace = "io.github.anetesa.elm327.shared"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo)
            dependencies {
                implementation(project(":core"))
                implementation(libs.coroutines.core)
                implementation(libs.ktor.network)
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.material3)
            }
        }
        androidMain.dependencies {
            implementation(libs.coroutines.android)
        }
    }
}
