plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val buildNumber = (System.getenv("VERSION_CODE") ?: "1").toInt()
android {
    namespace = "it.mdovideo.trading"
    compileSdk = 35
    defaultConfig {
        applicationId = "it.mdovideo.trading"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }
    val keyFile = System.getenv("TRADING_KEY_FILE")
    if (!keyFile.isNullOrBlank() && file(keyFile).isFile) {
        signingConfigs { create("releaseKey") {
            storeFile = file(keyFile)
            storePassword = System.getenv("TRADING_KEY_PASSWORD")
            keyAlias = "trading"
            keyPassword = System.getenv("TRADING_KEY_PASSWORD")
        } }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (!keyFile.isNullOrBlank() && file(keyFile).isFile) signingConfig = signingConfigs.getByName("releaseKey")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
