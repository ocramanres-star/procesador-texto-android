package com.procesadortexto.shared.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*

/** Con el cuadro Opciones abierto, va a la página [tab] por su grupo (RF-059). */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.opciones(tab: OptionsTab) {
    fun pulsar(label: String) {
        val pestana = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        onAllNodes(hasText(label) and pestana).onLast().performScrollTo().performClick()
        waitForIdle()
    }
    pulsar(tab.group.label)
    if (tab.group.tabs.size > 1) pulsar(tab.label)
}
