import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // Android: plataforma prioritaria (RNF-004)
    android {
        namespace = "com.procesadortexto.shared"
        // La misma que androidApp (37.2): Compose 1.13 la exige al compilar la versión que se instala.
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = 2
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        androidResources {
            enable = true
        }
    }

    // Escritorio JVM, para Windows (RNF-004)
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.compose.material3)
            // Fuentes incluidas en la app (DT-004) y lectura de imágenes del .docx (Apache 2.0).
            implementation(libs.compose.components.resources)
            // Para abrir y guardar sin bloquear la interfaz (Apache 2.0).
            api(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            // Botón Atrás del sistema (Apache 2.0).
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        // Pruebas de la interfaz en escritorio: pulsar y desplazar como el usuario (Apache 2.0).
        getByName("desktopTest").dependencies {
            implementation(libs.compose.ui.test)
        }
    }
}

// Recursos comunes: las fuentes libres de composeResources/font (DT-004).
compose.resources {
    packageOfResClass = "com.procesadortexto.shared.resources"
    publicResClass = false
    generateResClass = always
}
