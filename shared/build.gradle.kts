plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

/**
 * Gemeinsamer Code für Android und PC (Windows/Linux): Notizen, Speicher, Sync, Verschlüsselung, Oberfläche.
 * commonMain enthält fast alles (auch fürs iPhone), jvmShared nur JVM-Teile (BouncyCastle, java.net), iosMain das iPhone-Gegenstück.
 */
kotlin {
    androidTarget { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    jvm("desktop") { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { t ->
        t.binaries.framework { baseName = "PocketNoteKit"; isStatic = true }
    }
    sourceSets {
        val commonMain by getting {
            dependencies {
                api(compose.runtime)
                api(compose.foundation)
                api(compose.material3)
                api("org.jetbrains.compose.material:material-icons-core:1.7.3")  // nur Basis-Icons: hält die PC-Version klein
                api(compose.ui)
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
                api("com.squareup.okio:okio:3.16.4")                      // Dateien auf allen Plattformen
                api("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                api("org.jetbrains.kotlinx:atomicfu:0.29.0")             // Sperren (auch iPhone)
            }
        }
        val jvmShared by creating {
            dependsOn(commonMain)
            dependencies {
                api("org.bouncycastle:bcprov-jdk18on:1.79")   // X25519, ML-KEM, Ed25519 (iPhone: reines Kotlin)
            }
        }
        val iosMain by creating { dependsOn(commonMain) }
        val iosArm64Main by getting { dependsOn(iosMain) }
        val iosSimulatorArm64Main by getting { dependsOn(iosMain) }
        val androidMain by getting {
            dependsOn(jvmShared)
            dependencies {
                api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
                implementation("androidx.activity:activity-compose:1.10.1")
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("com.google.zxing:core:3.5.3")
                implementation("com.journeyapps:zxing-android-embedded:4.3.0") { isTransitive = false }  // QR-Scanner mit Kamera
                implementation("androidx.documentfile:documentfile:1.0.1")     // Ordner-Import
            }
        }
        val desktopMain by getting {
            dependsOn(jvmShared)
            dependencies {
                api("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("junit:junit:4.13.2")
                implementation("com.google.zxing:javase:3.5.3")   // QR-Code-Test (Lesen)
            }
        }
    }
}

android {
    namespace = "app.pocketnote.shared"
    compileSdk = 35
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { disable += "GradleDependency" }
}
