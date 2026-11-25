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

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}
