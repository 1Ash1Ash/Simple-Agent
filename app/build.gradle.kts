plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "de.simpleagent"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "de.simpleagent"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 36
        // In GitHub Actions zählt die Laufnummer hoch, damit jedes Update als neuer gilt.
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        val beta = rootProject.file("KANAL").readText().trim() == "beta"
        versionName = "1.$versionCode" + if (beta) " Beta" else ""
        buildConfigField("boolean", "BETA", "$beta")
        ndk { abiFilters += (providers.gradleProperty("abi").getOrElse("arm64-v8a")).split(",") }
        externalNativeBuild {
            cmake {
                // Kein einzelnes Ziel nennen: Sonst fehlen die CPU-Varianten von llama.cpp in der APK.
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON", "-DANDROID_STL=c++_shared",
                )
            }
        }
    }

    signingConfigs {
        System.getenv("KEYSTORE_DATEI")?.let { datei ->
            create("fest") {
                storeFile = file(datei)
                storePassword = System.getenv("KEYSTORE_PASSWORT")
                keyAlias = "simpleagent"
                keyPassword = System.getenv("KEYSTORE_PASSWORT")
            }
        }
    }

    buildTypes {
        release { signingConfig = signingConfigs.findByName("fest") }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += "onnx" }
    packaging {
        // llama.cpp sucht seine CPU-Varianten als Dateien im Bibliotheksordner.
        jniLibs { useLegacyPackaging = true; excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so") }
        resources { excludes += listOf("META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*,INDEX.LIST}", "META-INF/*.kotlin_module") }
    }
    testOptions { unitTests { isReturnDefaultValues = true; isIncludeAndroidResources = true } }
    lint { abortOnError = true; checkReleaseBuilds = false }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    // Nur für Weckwort-Dateien im Format .tflite, angesprochen aus weckwort.cpp.
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    // Packt die Modelle aus, die auf Wunsch geladen werden (.tar.bz2).
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("com.anthropic:anthropic-java:3.27.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250517")
}
