import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
}

group = "com.sebastian"
version = "1.0"

android {
    namespace = "com.sebastian.comun"
    compileSdk = 36
    defaultConfig {
        minSdk = 30            // como las apps Qt de antes (celulares de la familia: Android 15-16)
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // X25519 (con punto de partida propio), BLAKE2b, ChaCha20 y Poly1305: lo mismo que Monocypher en la PC
    api("org.bouncycastle:bcprov-jdk18on:1.79")
    val compose = platform("androidx.compose:compose-bom:2025.05.00")
    api(compose)
    api("androidx.compose.ui:ui")
    api("androidx.compose.foundation:foundation")
    api("androidx.compose.material3:material3")
    api("androidx.activity:activity-compose:1.10.1")
    api("androidx.core:core-ktx:1.16.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    // org.json de verdad: el de android.jar en las pruebas de la JVM solo tira «Stub!»
    testImplementation("org.json:json:20240303")
}
