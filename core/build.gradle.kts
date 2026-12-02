import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/** The adapter and the cars, in common Kotlin (jvm and iOS): no platform code here. */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.coroutines.core)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}

/** The emulator on this computer as a Wi-Fi adapter: `./gradlew :core:runServer --args=octavia`. */
tasks.register<JavaExec>("runServer") {
    val main = kotlin.jvm().compilations["main"]
    classpath = files(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("io.github.anetesa.elm327.DesktopServerKt")
    dependsOn("jvmMainClasses")
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}
