package com.aegis.app.translate

import kotlinx.coroutines.flow.StateFlow

interface TranslationManager {
    val downloadedModels: StateFlow<List<String>>
    val isDownloading: StateFlow<Boolean>

    suspend fun downloadModel(languageCode: String): Boolean
    fun deleteModel(languageCode: String)
    fun wipeAllModels()
    suspend fun translate(text: String, languageCode: String): String?
}
