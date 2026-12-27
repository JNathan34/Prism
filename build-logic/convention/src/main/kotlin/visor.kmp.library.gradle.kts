import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

// Prism targets Android. Compile the portable core for the JVM only.
kotlin {
    // Ecdh's key type differs per platform.
    compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")

    jvm {
        // The phone runs this code, so only the JDK 17 API, whichever JDK runs Gradle.
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
}
