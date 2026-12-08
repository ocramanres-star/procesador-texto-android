rootProject.name = "procesador-texto"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

// Código común (motor .docx, maquetación, interfaz): DT-001
include(":shared")
// App de Android, plataforma prioritaria: RNF-004
include(":androidApp")
// App de escritorio JVM para Windows, plataforma secundaria: RNF-004
include(":desktopApp")
