package com.aegis.app.ui.navigation

/**
 * Every destination in the app.
 *
 * A sealed hierarchy plus the small [Navigator] back stack, rather than a navigation
 * library: at this stage there are no deep links or saved-state requirements to justify
 * the dependency, and destinations carry typed arguments for free. If deep linking or
 * process-death restoration is needed later, only [Navigator] and the shell change.
 */
sealed interface Screen {

    /** Title shown in the app bar. */
    val title: String

    data object Onboarding : Screen {
        override val title = "Aegis"
    }

    data object Register : Screen {
        override val title = "Create account"
    }

    data object Login : Screen {
        override val title = "Unlock"
    }

    data object Conversations : Screen {
        override val title = "Conversations"
    }

    data class Chat(val conversationId: String, val displayName: String) : Screen {
        override val title = displayName
    }

    data object AddContact : Screen {
        override val title = "Add contact"
    }

    data object Groups : Screen {
        override val title = "Groups"
    }

    data object Settings : Screen {
        override val title = "Settings"
    }

    data class InAppBrowser(val initialUrl: String = "https://duckduckgo.com") : Screen {
        override val title = "Tor Browser"
    }
}
