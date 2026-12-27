plugins {
    id("visor.android.application")
    id("visor.android.compose")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.macedonga.visor"

    defaultConfig {
        applicationId = "uk.plexpoint.prism"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 7
        versionName = "0.7.0"
        // Prism has a different signing key and must never suggest an upstream APK.
        buildConfigField("boolean", "TAGGED", "false")
    }

    // The release script signs after Gradle exits, keeping signing material out of the configuration cache.
    buildTypes {
        release {
            isMinifyEnabled = false
            // Phones only; the emulator runs debug builds.
            ndk { abiFilters += listOf("arm64-v8a") }
        }
    }

    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("prismJni").get().asFile)
    // Never include the old Android-microphone keyword models, even after upgrading an existing build tree.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("glassesAssets").get().asFile)
    val voiceFixtures = providers.environmentVariable("PRISM_VOICE_FIXTURES").orNull
    val nativeVoice = rootProject.file(".prism-deps/sherpa-onnx-v2.0.4-win-x64-jni/lib")
    val voiceAssets = rootProject.file(".prism-deps/assets/voice")
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "3g"
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            it.jvmArgs("--enable-native-access=ALL-UNNAMED")
            if (!voiceFixtures.isNullOrBlank()) {
                it.systemProperty("prism.voice.fixtures", voiceFixtures)
                it.systemProperty("prism.voice.assets", voiceAssets.absolutePath)
                it.systemProperty("prism.speech.assets", voiceAssets.resolveSibling("speech").absolutePath)
                it.systemProperty("prism.voice.lib", nativeVoice.absolutePath)
                it.jvmArgs("-Djava.library.path=" + nativeVoice.absolutePath)
                it.environment("Path", nativeVoice.absolutePath + ";" + System.getenv("Path"))
            }
        }
    }
    buildFeatures { buildConfig = true }

    // The glasses' model, stored uncompressed so the stage reads it without inflating.
    androidResources {
        noCompress += "glb"
        noCompress += "onnx"
        noCompress += "bin"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Camera access is optional at runtime. Meta's own Developer Mode allows a personal build.
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    implementation(files(rootProject.file(".prism-deps/sherpa-onnx-2.0.4.aar")))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(project(":core:design"))
    implementation(project(":core:protocol"))
    implementation(project(":core:transport"))
    implementation(project(":core:session"))
    implementation(project(":core:identity"))
    implementation(project(":core:connection"))
    implementation(project(":core:media"))
    implementation(project(":core:settings"))
    implementation(project(":core:assistant"))
    implementation(project(":core:link"))
    // The screens the iPhone app shows too.
    implementation(project(":shared"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.browser)
    implementation(libs.visor.kit)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.androidx.media)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    // Reads a computer's code: Settings > Computers.
    implementation(libs.androidx.camera.core)
    implementation(libs.zxing.cpp)

    // The Android build is the .aar; the module's main artifact is the desktop jar.
    implementation(libs.zstd.jni) {
        artifact {
            type = "aar"
            extension = "aar"
        }
    }

    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)
}

val stageGlassesVoice = tasks.register<Sync>("stageGlassesVoice") {
    from(rootProject.file(".prism-deps/assets")) {
        include("speech/**", "voice/english/**", "voice/silero_vad.onnx")
    }
    into(layout.buildDirectory.dir("glassesAssets"))
}
tasks.named("preBuild").configure { dependsOn(stageGlassesVoice) }
