package com.aegis.app.translate

import com.aegis.app.net.RelayClient
import com.aegis.app.storage.EncryptedModelStorage
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AndroidTranslationManager(
    private val storage: EncryptedModelStorage,
    private val translator: BergamotTranslator,
    private val relayClient: RelayClient,
    private val httpClient: HttpClient,
    private val baseUrl: String = "http://aegis-onion-service.onion"
) : TranslationManager {

    private val scope = CoroutineScope(Dispatchers.IO)

    private val _downloadedModels = MutableStateFlow(storage.listModels())
    override val downloadedModels: StateFlow<List<String>> = _downloadedModels.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    override val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    override suspend fun downloadModel(languageCode: String): Boolean {
        _isDownloading.value = true
        return try {
            val response = httpClient.get("$baseUrl/models/$languageCode.bin")
            val modelData = response.readRawBytes()

            storage.saveModel(languageCode, modelData)
            _downloadedModels.value = storage.listModels()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            _isDownloading.value = false
        }
    }

    override fun deleteModel(languageCode: String) {
        storage.deleteModel(languageCode)
        _downloadedModels.value = storage.listModels()
    }

    override fun wipeAllModels() {
        storage.wipeAllModels()
        _downloadedModels.value = emptyList()
    }

    override suspend fun translate(text: String, languageCode: String): String? {
        return translator.translate(text, languageCode)
    }
}
