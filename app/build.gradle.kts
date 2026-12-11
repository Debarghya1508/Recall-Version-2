import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val keystorePropertiesFile = rootProject.layout.projectDirectory.file("keystore.properties")
val keystorePropertiesContent = providers.fileContents(keystorePropertiesFile).asText.orNull
val keystoreProps = Properties().apply {
    if (!keystorePropertiesContent.isNullOrBlank()) {
        load(keystorePropertiesContent.reader())
    }
}

fun releaseConfigValue(envName: String, propKey: String): String? =
    providers.environmentVariable(envName).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseStoreFilePath = releaseConfigValue("RECALL_RELEASE_STORE_FILE", "storeFile")
val releaseStorePassword = releaseConfigValue("RECALL_RELEASE_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = releaseConfigValue("RECALL_RELEASE_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = releaseConfigValue("RECALL_RELEASE_KEY_PASSWORD", "keyPassword")
val resolvedKeystoreFile = releaseStoreFilePath
    ?.let { rootProject.layout.projectDirectory.file(it).asFile }
    ?.takeIf { it.exists() }
val hasReleaseSigning = resolvedKeystoreFile != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "com.recall.app"

    defaultConfig {
        applicationId = "com.recall.app"
        targetSdk = 36
        versionCode = 4
        versionName = "1.4.0"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = resolvedKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    bundle {
        abi { enableSplit = true }
        density { enableSplit = true }
        language { enableSplit = false }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:security"))
    implementation(project(":core:media"))
    implementation(project(":core:ai"))
    implementation(project(":core:retrieval"))
    implementation(project(":core:notifications"))
    implementation(project(":core:ui"))

    implementation(project(":feature:onboarding"))
    implementation(project(":feature:home"))
    implementation(project(":feature:ingestion"))
    implementation(project(":feature:search"))
    implementation(project(":feature:lens"))
    implementation(project(":feature:collections"))
    implementation(project(":feature:reminders"))
    implementation(project(":feature:ask"))
    implementation(project(":feature:memories"))
    implementation(project(":feature:clean"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.coil3.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
