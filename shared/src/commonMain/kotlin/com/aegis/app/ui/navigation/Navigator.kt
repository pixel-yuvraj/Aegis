package com.aegis.app.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf

@Stable
class Navigator(start: Screen) {

    private val backStack = mutableStateListOf(start)

    val current: Screen get() = backStack.last()

    val canGoBack: Boolean get() = backStack.size > 1

    fun push(screen: Screen) {
        backStack.add(screen)
    }

    fun pop() {
        if (canGoBack) backStack.removeAt(backStack.lastIndex)
    }

    /**
     * Clears history and starts again at [screen].
     *
     * Used on unlock and on lock. This is a security requirement, not a convenience:
     * after the duress password opens the decoy, or after the kill switch runs, no
     * back-stack entry may survive that could navigate back into the previous session's
     * screens.
     */
    fun resetTo(screen: Screen) {
        backStack.clear()
        backStack.add(screen)
    }
}
