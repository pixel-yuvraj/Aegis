package com.aegis.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aegis.app.di.AppGraph
import com.aegis.app.di.LoginResult
import com.aegis.app.di.RegistrationResult
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Registration and login — consumers of [AppGraph].
 */
@Composable
fun RegisterScreen(nav: Navigator, graph: AppGraph?, modifier: Modifier = Modifier) {
    if (graph == null) {
        AuthScaffold("Create account", "Preview — the object graph is not wired here.", modifier) {}
        return
    }

    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var duress by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recoveryCode by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    recoveryCode?.let { code ->
        AuthScaffold(
            "Your recovery code",
            "Write this down and keep it somewhere safe. It is shown once and never stored " +
                "on this device or by the relay — it is the only way back into the account " +
                "if the password is lost.",
            modifier,
        ) {
            Text(
                code,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline)
                    .padding(16.dp),
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = { nav.resetTo(Screen.Conversations) }) {
                Text("I have saved it — continue")
            }
        }
        return
    }

    AuthScaffold(
        "Create account",
        "Enter your phone number and password. The duress password opens a decoy account.",
        modifier,
    ) {
        OutlinedTextField(
            value = phone,
            onValueChange = { input ->
                if (input.all { it.isDigit() }) {
                    phone = input
                }
            },
            label = { Text("Phone number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = confirm, onValueChange = { confirm = it },
            label = { Text("Confirm password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = duress, onValueChange = { duress = it },
            label = { Text("Duress password (opens decoy)") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                when {
                    password.isEmpty() -> error = "A password is required."
                    password != confirm -> error = "The passwords do not match."
                    duress == password -> error = "The duress password must differ from the real one."
                    phone.isBlank() -> error = "Phone number is required."
                    else -> {
                        busy = true
                        error = null
                        scope.launch(Dispatchers.Default) {
                            val result = graph.register(
                                realPassword = password.toCharArray(),
                                duressPassword = duress.toCharArray(),
                                phoneNumber = phone.trim(),
                            )
                            when (result) {
                                is RegistrationResult.Registered -> recoveryCode = result.recoveryCode
                                RegistrationResult.AlreadyProvisioned ->
                                    error = "An account already exists on this device. Sign out first."
                                RegistrationResult.InvalidInput ->
                                    error = "The duress password must differ from the real one."
                                RegistrationResult.Failed ->
                                    error = "Registration failed. Check that the relay is reachable, then try again."
                            }
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Registering…" else "Create account") }
    }
}

/**
 * Login: password unlocks the local vault (real or decoy).
 */
@Composable
fun LoginScreen(nav: Navigator, graph: AppGraph?, modifier: Modifier = Modifier) {
    if (graph == null) {
        AuthScaffold("Unlock", "Preview — the object graph is not wired here.", modifier) {}
        return
    }

    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AuthScaffold(
        "Unlock",
        "Enter your phone number and password to unlock your vault and sign in to the relay.",
        modifier,
    ) {
        OutlinedTextField(
            value = phone,
            onValueChange = { input ->
                if (input.all { it.isDigit() }) {
                    phone = input
                }
            },
            label = { Text("Phone number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                when {
                    phone.isBlank() -> error = "Phone number is required."
                    password.isEmpty() -> error = "Password is required."
                    else -> {
                        busy = true
                        error = null
                        scope.launch(Dispatchers.Default) {
                            val result = graph.login(phone.trim(), password.toCharArray())
                            when (result) {
                                is LoginResult.Opened -> {
                                    nav.resetTo(Screen.Conversations)
                                }
                                LoginResult.Rejected -> error = "Incorrect phone number or password."
                            }
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Unlocking…" else "Unlock") }
    }
}

/** The shared two-column layout. */
@Composable
private fun AuthScaffold(
    headline: String,
    body: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Text(headline, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        content()
    }
}
