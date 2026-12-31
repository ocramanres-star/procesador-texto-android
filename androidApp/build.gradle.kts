import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// AGP 9 incluye Kotlin de serie: no hace falta el plugin kotlin-android.
plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.procesadortexto.app"
    // Compose 1.13 exige compilar contra la API 37.1 o superior; se usa 37.2.
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.procesadortexto.app"
        minSdk = libs.versions.android.minSdk.get().toInt() // RNF-004: Android 8.0
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 68
        versionName = "0.47.0" // igual que AppInfo.VERSION
    }

    // Clave de depuración fija guardada en el repositorio: así cada APK nuevo de
    // GitHub Actions se instala encima del anterior sin desinstalar la app.
    // Es solo para depuración; nunca se usará para publicar.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        // La que se instala: sin depuración, Android la ejecuta optimizada, y R8 quita lo que no se usa.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // La misma clave que la de depuración: se instala encima de las versiones anteriores.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(projects.shared)
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.kotlin.test)
    testImplementation(kotlin("test-junit"))
}
