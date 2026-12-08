import java.security.KeyStore
import java.security.MessageDigest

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
        versionCode = 33
        versionName = "0.1.32"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isDebuggable = false
            // Preserve the signing identity of the APKs already installed by users.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val existingSigning = android.signingConfigs.getByName("debug")
val existingStore = existingSigning.storeFile
val existingStorePassword = existingSigning.storePassword
val existingKeyAlias = existingSigning.keyAlias
val verifyReleaseSigningCertificate = tasks.register("verifyReleaseSigningCertificate") {
    doLast {
        val store = existingStore?.takeIf { it.isFile }
            ?: error("Restore the existing Hongguo Assistant keystore before building a release.")
        val keyStore = KeyStore.getInstance(store, existingStorePassword?.toCharArray())
        val certificate = keyStore.getCertificate(existingKeyAlias)
            ?: error("The existing Hongguo Assistant signing certificate was not found.")
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        check(digest == "f458be6c8f222d3151260d4ad7a2e393b132a37b169a4f5bd4cb9552e4f8566e") {
            "The signing certificate cannot update the published Hongguo Assistant APKs."
        }
    }
}

tasks.matching { it.name == "validateSigningRelease" }.configureEach {
    dependsOn(verifyReleaseSigningCertificate)
}

dependencies {
    implementation(project(":module-ui"))
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
}

