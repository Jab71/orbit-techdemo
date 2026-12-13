import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Подпись релиза: ключ и пароли лежат локально (keystore.properties — не в git),
// см. setup-signing.ps1. Без файла собирается неподписанный release.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { keystoreProps.load(it) }
}

// Fail-fast: релизная сборка без ключа запрещена (не раздавать unsigned).
val isReleaseTask = gradle.startParameter.taskNames.any { it.contains("Release") }
if (isReleaseTask) {
    if (!keystorePropsFile.exists()) {
        throw GradleException("keystore.properties not found. Run setup-signing.ps1 first.")
    }
    for (key in listOf("storeFile", "storePassword", "keyAlias", "keyPassword")) {
        if (keystoreProps.getProperty(key).isNullOrBlank()) {
            throw GradleException("keystore.properties: missing '$key'. Run setup-signing.ps1.")
        }
    }
    if (!file(keystoreProps.getProperty("storeFile")).exists()) {
        throw GradleException("Keystore file not found: ${keystoreProps.getProperty("storeFile")}")
    }
}

android {
    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    namespace = "com.example.orbitdemo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.orbitdemo"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    testImplementation("junit:junit:4.13.2")
}
