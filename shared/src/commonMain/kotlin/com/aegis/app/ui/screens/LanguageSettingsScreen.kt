package com.aegis.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aegis.app.di.AppGraph
import com.aegis.app.ui.components.AegisIcons
import com.aegis.app.ui.navigation.Navigator
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageSettingsScreen(
    nav: Navigator,
    graph: AppGraph?,
    modifier: Modifier = Modifier,
) {
    if (graph == null) return

    val translationManager = graph.translationManager
    val downloadedModels by translationManager.downloadedModels.collectAsState()
    val downloadingModels by translationManager.downloadingModels.collectAsState()
    val scope = rememberCoroutineScope()

    val supportedLanguages = listOf(
        "en" to "English",
        "es" to "Spanish",
        "hi" to "Hindi",
        "fr" to "French",
        "de" to "German",
        "ja" to "Japanese",
        "ar" to "Arabic"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offline Translation") },
                navigationIcon = {
                    IconButton(onClick = { nav.pop() }) {
                        Icon(AegisIcons.Back, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text(
                "Manage offline language models. Models are downloaded securely and run strictly on-device to protect your privacy.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(supportedLanguages, key = { it.first }) { (code, name) ->
                    val isDownloaded = downloadedModels.contains(code)
                    val isDownloading = downloadingModels.contains(code)

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge)
                                if (isDownloading) {
                                    Text("Downloading...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                } else if (isDownloaded) {
                                    Text("Downloaded", style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color(0xFF4CAF50))
                                } else {
                                    Text("Not Downloaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            
                            if (!isDownloaded && !isDownloading) {
                                TextButton(onClick = { scope.launch { translationManager.downloadModel(code) } }) {
                                    Text("Download")
                                }
                            } else if (isDownloaded) {
                                TextButton(onClick = { translationManager.deleteModel(code) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
