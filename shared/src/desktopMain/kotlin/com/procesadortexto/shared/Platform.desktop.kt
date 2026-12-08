package com.procesadortexto.shared

actual fun platformName(): String = "Escritorio (${System.getProperty("os.name")})"
