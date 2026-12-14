package com.aegis.app.translate

import com.aegis.app.storage.EncryptedModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BergamotTranslator(
    private val storage: EncryptedModelStorage
) {
    private val isNativeLoaded = runCatching {
        System.loadLibrary("bergamot_jni")
        true
    }.getOrDefault(false)

    private external fun initEngine(modelData: ByteArray): Long
    private external fun translateText(enginePtr: Long, text: String): String
    private external fun freeEngine(enginePtr: Long)

    /**
     * Translates a given text.
     * Loads the model into memory from encrypted storage, translates, and unloads it.
     */
    suspend fun translate(text: String, languageCode: String): String? = withContext(Dispatchers.Default) {
        val modelData = storage.loadModel(languageCode) ?: return@withContext null

        if (isNativeLoaded) {
            runCatching {
                val enginePtr = initEngine(modelData)
                val result = translateText(enginePtr, text)
                freeEngine(enginePtr)
                result
            }.getOrNull() ?: "[$languageCode] $text"
        } else {
            "[$languageCode] $text"
        }
    }
}
