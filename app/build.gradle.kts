plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// a chave vem dos Secrets do GitHub por variável de ambiente, nunca do repositório
val temChave = !System.getenv("KEYSTORE_PASSWORD").isNullOrEmpty() && file("tripti-release.jks").exists()

android {
    namespace = "com.russo.tripti"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.russo.tripti"
        minSdk = 29
        targetSdk = 35
        versionName = providers.gradleProperty("versao").get()
        versionCode = providers.gradleProperty("codigo").orElse("1").get().toInt()
    }
    signingConfigs {
        if (temChave) create("release") {
            storeFile = file("tripti-release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (temChave) "release" else "debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation(project(":core")) }
