package com.aegis.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

    val translationManager = null // To be injected properly via AppGraph when fully integrated.
    // For now, mock the UI state to demonstrate the layout.
    var downloadedModels by remember { mutableStateOf(listOf("Spanish (es)", "French (fr)")) }
    var isDownloading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offline Translation") },
                navigationIcon = {
                    IconButton(onClick = { nav.pop() }) {
                        Icon(AegisIcons.Lock, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text(
                "Manage offline language models. Models are downloaded securely over Tor and stored encrypted.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (isDownloading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(16.dp))
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(downloadedModels) { model ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(model, style = MaterialTheme.typography.bodyLarge)
                            IconButton(
                                onClick = {
                                    // mock delete
                                    downloadedModels = downloadedModels.filter { it != model }
                                }
                            ) {
                                Icon(
                                    AegisIcons.Key, // using mock icon
                                    contentDescription = "Uninstall",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
