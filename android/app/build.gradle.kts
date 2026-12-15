import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// La clave de firma vive fuera del repositorio; sin ella el APK release sale sin firmar.
val keyFile = File(System.getProperty("user.home"), ".glucofree/keystore.properties")
val keys = Properties().apply { if (keyFile.exists()) keyFile.inputStream().use(::load) }

// La versión se define una sola vez, en el archivo VERSION de la raíz.
val appVersion = rootDir.resolve("../VERSION").readText().trim()
val (major, minor, patch) = appVersion.split(".").map(String::toInt)

android {
    namespace = "com.sensorfree"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.sensorfree"
        minSdk = 26
        targetSdk = 35
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = appVersion
    }
    if (keys.isNotEmpty()) {
        signingConfigs.create("release") {
            storeFile = File(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("password")
            keyAlias = "glucofree"
            keyPassword = keys.getProperty("password")
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
