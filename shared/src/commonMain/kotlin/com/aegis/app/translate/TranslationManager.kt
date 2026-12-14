package com.aegis.app.translate

import kotlinx.coroutines.flow.StateFlow

interface TranslationManager {
    val downloadedModels: StateFlow<List<String>> // Returns BCP-47 codes like "en", "es", "hi"
    val downloadingModels: StateFlow<Set<String>> // Returns codes currently downloading

    var targetLanguage: String

    suspend fun refreshDownloadedModels()
    suspend fun downloadModel(languageCode: String): Boolean
    fun deleteModel(languageCode: String)
    fun wipeAllModels()
    suspend fun translate(text: String, targetLanguage: String): String?
}
