package com.aegis.app.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Global state manager for the Inbuilt Tor Web Browser.
 *
 * Supports full-screen browsing, background minimization (so users can seamlessly return
 * to chats, type messages, and re-expand the browser), JS toggles, bookmarks, and zero-trace session teardown.
 */
object TorBrowserState {
    var isOpen by mutableStateOf(false)
        private set

    var isMinimized by mutableStateOf(false)
        private set

    var currentUrl by mutableStateOf("https://check.torproject.org")
        private set

    var pageTitle by mutableStateOf("Tor Browser")
        private set

    var isLoading by mutableStateOf(false)

    var canGoBack by mutableStateOf(false)

    var canGoForward by mutableStateOf(false)

    var isJsEnabled by mutableStateOf(true)

    // A simple var for bookmarks. We'll hydrate it from SQL on startup.
    var bookmarks by mutableStateOf(
        setOf(
            "https://check.torproject.org",
            "http://duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
        )
    )

    var requestedUrl by mutableStateOf<String?>(null)

    var goBackAction by mutableStateOf<(() -> Boolean)?>(null)

    // Injected by AegisApp to flush bookmarks to LocalMeta
    var onBookmarksChanged: ((Set<String>) -> Unit)? = null

    fun initializeBookmarks(saved: Set<String>) {
        if (saved.isNotEmpty()) {
            bookmarks = saved
        }
    }

    fun open(url: String = "https://check.torproject.org") {
        currentUrl = url
        requestedUrl = url
        pageTitle = url
        isOpen = true
        isMinimized = false
    }

    fun minimize() {
        if (isOpen) {
            isMinimized = true
        }
    }

    fun expand() {
        if (isOpen) {
            isMinimized = false
        }
    }

    fun close() {
        isOpen = false
        isMinimized = false
        requestedUrl = null
        currentUrl = "https://check.torproject.org"
        pageTitle = "Tor Browser"
        isLoading = false
        canGoBack = false
        canGoForward = false
    }

    fun updateUrl(url: String) {
        currentUrl = url
        if (pageTitle.isBlank() || pageTitle.startsWith("http")) {
            pageTitle = url
        }
    }

    fun loadUrl(url: String) {
        requestedUrl = url
        currentUrl = url
    }

    fun toggleJs() {
        isJsEnabled = !isJsEnabled
        requestedUrl = currentUrl
    }

    fun isBookmarked(url: String = currentUrl): Boolean {
        val clean = cleanUrl(url)
        return bookmarks.any { cleanUrl(it) == clean }
    }

    fun toggleBookmark(url: String = currentUrl) {
        val clean = cleanUrl(url)
        if (isBookmarked(clean)) {
            bookmarks = bookmarks.filter { cleanUrl(it) != clean }.toSet()
        } else {
            bookmarks = bookmarks + clean
        }
        onBookmarksChanged?.invoke(bookmarks)
    }

    private fun cleanUrl(input: String): String {
        return input.trim().removeSuffix("/")
    }
}

