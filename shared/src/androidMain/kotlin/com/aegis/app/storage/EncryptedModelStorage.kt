package com.aegis.app.storage

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.File

class EncryptedModelStorage(private val context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }

    fun saveModel(languageCode: String, data: ByteArray) {
        val file = File(modelsDir, "$languageCode.bin")
        if (file.exists()) file.delete()

        val encryptedFile = EncryptedFile.Builder(
            context,
            file,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        encryptedFile.openFileOutput().use { outputStream ->
            outputStream.write(data)
            outputStream.flush()
        }
    }

    fun loadModel(languageCode: String): ByteArray? {
        val file = File(modelsDir, "$languageCode.bin")
        if (!file.exists()) return null

        val encryptedFile = EncryptedFile.Builder(
            context,
            file,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        return encryptedFile.openFileInput().use { inputStream ->
            inputStream.readBytes()
        }
    }

    fun deleteModel(languageCode: String) {
        File(modelsDir, "$languageCode.bin").delete()
    }

    fun listModels(): List<String> {
        return modelsDir.listFiles()?.map { it.nameWithoutExtension } ?: emptyList()
    }

    fun wipeAllModels() {
        modelsDir.listFiles()?.forEach { it.delete() }
    }
}
