import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(projects.shared)
    // Compose para escritorio llega desde shared; Swing da el hilo principal de la ventana.
    implementation(libs.kotlinx.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "com.procesadortexto.desktop.MainKt"
        nativeDistributions {
            // Windows es la plataforma secundaria (RNF-004); el instalador llegará en una fase posterior.
            targetFormats(TargetFormat.Msi)
            packageName = "PiWord"
            packageVersion = "1.0.0"
            windows { iconFile.set(project.file("icono.ico")) }
        }
    }
}
