package com.procesadortexto.shared.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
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
    // Las pestañas se van con la página al desplazarla: se vuelve arriba del todo.
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(tab.group.label))).onLast()
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
    waitForIdle()
    pulsar(tab.group.label)
    if (tab.group.tabs.size > 1) pulsar(tab.label)
}
