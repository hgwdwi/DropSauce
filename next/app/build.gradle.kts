import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlinx.serialization)
}

android {
    namespace = "io.github.hgwdwi.tsubakireader.next"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.hgwdwi.tsubakireader.next"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.2.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Reuse the repository's audited Mihon source API surface instead of maintaining a divergent stub.
    sourceSets {
        getByName("main") {
            java.srcDir("../../app/src/main/kotlin/eu/kanade/tachiyomi/source")
            java.srcDir("../../app/src/main/kotlin/eu/kanade/tachiyomi/util/lang")
            java.srcDir("../../app/src/main/kotlin/tachiyomi/core/common/preference")
            java.srcDir("../../app/src/main/kotlin/tachiyomi/core/common/util/lang")
            listOf(
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/AndroidCookieJar.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/JavaScriptEngine.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/NetworkHelper.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/OkHttpExtensions.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/ProgressListener.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/ProgressResponseBody.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/network/Requests.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/util/JsoupExtensions.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/util/RxExtension.kt",
                "../../app/src/main/kotlin/eu/kanade/tachiyomi/util/system/ChildFirstPathClassLoader.kt"
            ).forEach { java.srcFile(it) }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=kotlinx.serialization.ExperimentalSerializationApi")
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.compose.activity)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.protobuf)
    implementation(libs.kotlinx.serialization.json.okio)
    implementation(libs.rxjava)
    implementation(libs.quickJs)
    implementation(libs.injekt.core)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
}
