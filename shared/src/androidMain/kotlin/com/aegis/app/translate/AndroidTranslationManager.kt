package com.aegis.app.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class AndroidTranslationManager : TranslationManager {
    
    private val scope = CoroutineScope(Dispatchers.IO)
    private val modelManager = RemoteModelManager.getInstance()

    private val _downloadedModels = MutableStateFlow<List<String>>(emptyList())
    override val downloadedModels: StateFlow<List<String>> = _downloadedModels.asStateFlow()

    private val _downloadingModels = MutableStateFlow<Set<String>>(emptySet())
    override val downloadingModels: StateFlow<Set<String>> = _downloadingModels.asStateFlow()

    override var targetLanguage: String = "es"

    init {
        // Initial load
        scope.launch {
            refreshDownloadedModels()
        }
    }

    override suspend fun refreshDownloadedModels() = withContext(Dispatchers.IO) {
        try {
            val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
            _downloadedModels.value = models.map { it.language }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override suspend fun downloadModel(languageCode: String): Boolean = withContext(Dispatchers.IO) {
        val model = TranslateRemoteModel.Builder(languageCode).build()
        val conditions = DownloadConditions.Builder().build()
        _downloadingModels.update { it + languageCode }
        return@withContext try {
            modelManager.download(model, conditions).await()
            refreshDownloadedModels()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            _downloadingModels.update { it - languageCode }
        }
    }

    override fun deleteModel(languageCode: String) {
        val model = TranslateRemoteModel.Builder(languageCode).build()
        modelManager.deleteDownloadedModel(model).addOnSuccessListener {
            scope.launch {
                refreshDownloadedModels()
            }
        }
    }

    override fun wipeAllModels() {
        scope.launch {
            val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
            for (model in models) {
                modelManager.deleteDownloadedModel(model).await()
            }
            refreshDownloadedModels()
        }
    }

    override suspend fun translate(text: String, targetLanguage: String): String? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext text
        
        val languageIdentifier = LanguageIdentification.getClient()
        val detectedLang = try {
            languageIdentifier.identifyLanguage(text).await()
        } catch (e: Exception) {
            "und"
        } finally {
            languageIdentifier.close()
        }
        
        val sourceCode = if (detectedLang == "und") "en" else detectedLang
        if (sourceCode == targetLanguage) return@withContext text
        
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetLanguage)
            .build()
            
        val mlKitTranslator = Translation.getClient(options)
        
        return@withContext try {
            // Strictly offline on-device translation
            mlKitTranslator.downloadModelIfNeeded().await()
            mlKitTranslator.translate(text).await()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            mlKitTranslator.close()
        }
    }
}
