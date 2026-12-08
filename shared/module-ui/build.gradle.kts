plugins {
    id("com.android.library") version "9.2.0"
}

layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("module-ui"))

android {
    namespace = "local.xposed.ui"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
