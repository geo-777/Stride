plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Emit ASCII Java source so BuildConfig preserves international attribution.
fun buildConfigString(value: String): String = buildString {
    append('"')
    for (character in value) {
        when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> if (character in ' '..'~') append(character) else {
                append("\\u")
                append(character.code.toString(16).padStart(4, '0'))
            }
        }
    }
    append('"')
}

android {
    namespace = "com.stride.rpg"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.stride.rpg"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val configuredApiUrl = providers.gradleProperty("strideApiBaseUrl")
            .orElse(providers.environmentVariable("STRIDE_API_BASE_URL"))
            .orElse("https://api.stride.example")
            .get()
        buildConfigField("String", "API_BASE_URL", buildConfigString(configuredApiUrl))
        val configuredMapStyle = providers.gradleProperty("strideMapStyleUrl")
            .orElse(providers.environmentVariable("STRIDE_MAP_STYLE_URL"))
            .orElse("asset://stride_osm_style.json")
            .get()
        buildConfigField("String", "MAP_STYLE_URL", buildConfigString(configuredMapStyle))
        val configuredMapAttribution = providers.gradleProperty("strideMapAttribution")
            .orElse(providers.environmentVariable("STRIDE_MAP_ATTRIBUTION"))
            .orElse("\u00a9 OpenStreetMap contributors")
            .get()
        buildConfigField("String", "MAP_ATTRIBUTION", buildConfigString(configuredMapAttribution))
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
