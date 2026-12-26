plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ampAlias = System.getenv("AMP_ALIAS")
val ampKeyPassword = System.getenv("AMP_KEYPWD")
val ampStorePassword = System.getenv("AMP_STOREPWD")
val ampStorePath = System.getenv("AMP_STORE_FILE")
val ampSigningConfigured = listOf(ampAlias, ampKeyPassword, ampStorePassword, ampStorePath)
    .all { !it.isNullOrBlank() }

android {
    namespace = "com.sf12.amp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sf12.amp"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.3.1"
    }

    signingConfigs {
        if (ampSigningConfigured) {
            create("ampRelease") {
                storeFile = file(ampStorePath!!)
                storePassword = ampStorePassword
                keyAlias = ampAlias
                keyPassword = ampKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ampSigningConfigured) {
                signingConfig = signingConfigs.getByName("ampRelease")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
