plugins {
    id("com.android.application") version "9.2.0"
}

android {
    namespace = "local.xposed.sample"
    compileSdk = 37

    defaultConfig {
        applicationId = "local.xposed.sample"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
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
    implementation(project(":module-ui"))
    compileOnly("io.github.libxposed:api:102.0.0")
}
