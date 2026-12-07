plugins {
    id("com.android.application") version "9.2.0"
}

android {
    namespace = "local.hgmidroll"
    compileSdk = 37

    defaultConfig {
        applicationId = "local.hgmidroll"
        minSdk = 29
        targetSdk = 35
        versionCode = 19
        versionName = "0.1.18"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
}

