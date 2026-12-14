package com.aegis.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.aegis.app.di.AppGraph
import com.aegis.app.di.LoginResult
import com.aegis.app.di.RegistrationResult
import com.aegis.app.ui.components.AegisIcons
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Registration and login — consumers of [AppGraph].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RegisterScreen(nav: Navigator, graph: AppGraph?, modifier: Modifier = Modifier) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var duress by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }
    var duressVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val registerCardRequester = remember { BringIntoViewRequester() }
    val scrollState = rememberScrollState()

    val performRegister: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        when {
            password.isEmpty() -> error = "A password is required."
            password != confirm -> error = "The passwords do not match."
            duress.isNotEmpty() && duress == password -> error = "The duress password must differ from the real one."
            username.isBlank() -> error = "Username is required."
            else -> {
                busy = true
                error = null
                scope.launch(Dispatchers.Default) {
                    val result = graph?.register(
                        realPassword = password.toCharArray(),
                        duressPassword = duress.toCharArray(),
                        username = username.trim(),
                    )
                    when (result) {
                        is RegistrationResult.Registered -> {
                            nav.resetTo(Screen.Conversations)
                        }
                        RegistrationResult.AlreadyProvisioned ->
                            error = "An account with username '${username.trim()}' already exists on this device."
                        is RegistrationResult.ServerAccountExists ->
                            error = "An account with this username already exists on the server. Switch to Unlock to log in with your password."
                        RegistrationResult.InvalidInput ->
                            error = "The duress password must differ from the real one."
                        RegistrationResult.NetworkError ->
                            error = "Server connection timed out or unreachable. The server may be starting up — please wait a moment and try again."
                        RegistrationResult.Failed ->
                            error = "Registration failed. Check that the relay is reachable, then try again."
                        null -> {}
                    }
                    busy = false
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (nav.canGoBack) {
                IconButton(
                    onClick = nav::pop,
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surface,
                            shape = CircleShape,
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                            shape = CircleShape,
                        ),
                ) {
                    Icon(
                        imageVector = AegisIcons.ChevronLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Title & Subtitle
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Create Account",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Set up your vault and optional decoy password.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (graph == null) {
                Text(
                    "Preview — the object graph is not wired here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // First Card: Username, Password, Confirm
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    shadowElevation = 1.dp,
                    modifier = Modifier.bringIntoViewRequester(registerCardRequester)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Username Field
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Username",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            OutlinedTextField(
                                value = username,
                                onValueChange = { input ->
                                    val valid = input.filter { it.isLetterOrDigit() || it == '.' }
                                    username = valid.lowercase()
                                },
                                placeholder = { Text("e.g. rohit.sharma") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused) {
                                            scope.launch {
                                                delay(200)
                                                scrollState.animateScrollTo(scrollState.maxValue)
                                            }
                                        }
                                    },
                            )
                        }

                        // Password Field
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Password",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                placeholder = { Text("Enter vault password") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                leadingIcon = {
                                    Icon(
                                        imageVector = AegisIcons.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingIcon = {
                                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                        Icon(
                                            imageVector = if (passwordVisible) AegisIcons.EyeOff else AegisIcons.Eye,
                                            contentDescription = "Toggle password visibility",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                },
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        // Confirm Password Field
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Confirm Password",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            OutlinedTextField(
                                value = confirm,
                                onValueChange = { confirm = it },
                                placeholder = { Text("Re-enter vault password") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                visualTransformation = if (confirmVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                leadingIcon = {
                                    Icon(
                                        imageVector = AegisIcons.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingIcon = {
                                    IconButton(onClick = { confirmVisible = !confirmVisible }) {
                                        Icon(
                                            imageVector = if (confirmVisible) AegisIcons.EyeOff else AegisIcons.Eye,
                                            contentDescription = "Toggle confirm password visibility",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                },
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // Duress Password Card
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    shadowElevation = 1.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Duress Password",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Opens decoy vault",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        OutlinedTextField(
                            value = duress,
                            onValueChange = { duress = it },
                            placeholder = { Text("Optional decoy password") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = if (duressVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                                performRegister()
                            }),
                            leadingIcon = {
                                Icon(
                                    imageVector = AegisIcons.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            trailingIcon = {
                                IconButton(onClick = { duressVisible = !duressVisible }) {
                                    Icon(
                                        imageVector = if (duressVisible) AegisIcons.EyeOff else AegisIcons.Eye,
                                        contentDescription = "Toggle duress password visibility",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (graph != null) {
            Spacer(Modifier.height(8.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = performRegister,
                    enabled = !busy,
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (busy) "Registering…" else "Create Account",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "By continuing, you agree to Aegis's ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Terms & Privacy Policy",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        modifier = Modifier.clickable {
                            runCatching { uriHandler.openUri("https://aegis-relay-xiu7.onrender.com/terms") }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Login: password unlocks the local vault (real or decoy).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoginScreen(nav: Navigator, graph: AppGraph?, modifier: Modifier = Modifier) {
    val rememberedUsername = remember(graph) { graph?.getLastUsername() ?: "" }
    var isQuickUnlock by remember(rememberedUsername) { mutableStateOf(rememberedUsername.isNotBlank()) }
    var username by remember(rememberedUsername) { mutableStateOf(rememberedUsername) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val signInCardRequester = remember { BringIntoViewRequester() }
    val signInPasswordRequester = remember { BringIntoViewRequester() }
    val quickUnlockRequester = remember { BringIntoViewRequester() }
    val scrollState = rememberScrollState()

    val performUnlock: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        when {
            isQuickUnlock && password.isEmpty() -> error = "Password is required."
            !isQuickUnlock && username.isBlank() -> error = "Username is required."
            !isQuickUnlock && password.isEmpty() -> error = "Password is required."
            else -> {
                busy = true
                error = null
                scope.launch(Dispatchers.Default) {
                    val result = graph?.login(username.trim(), password.toCharArray())
                    when (result) {
                        is LoginResult.Opened -> {
                            nav.resetTo(Screen.Conversations)
                        }
                        LoginResult.Rejected -> error = "Incorrect username or password."
                        is LoginResult.AccountUnauthorized -> error = result.message
                        LoginResult.NetworkError -> error = "Server connection timed out or unreachable. Check your internet connection and try again."
                        is LoginResult.Unavailable -> error = "Device security store is busy or screen is locked. Please unlock your device and try again."
                        null -> {}
                    }
                    busy = false
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Top Navigation & Title
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                IconButton(
                    onClick = {
                        if (nav.canGoBack) {
                            nav.pop()
                        } else {
                            nav.resetTo(Screen.Onboarding)
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surface,
                            shape = CircleShape,
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                            shape = CircleShape,
                        ),
                ) {
                    Icon(
                        imageVector = AegisIcons.ChevronLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isQuickUnlock) "Unlock Vault" else "Sign In",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (isQuickUnlock) {
                            "Welcome back. Enter your password to unlock."
                        } else {
                            "Enter your username and password to unlock your vault."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Segmented Mode Switcher (Unlock Vault / Sign In)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Color(0xFFF0EEE9), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .background(
                            if (isQuickUnlock) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent,
                            CircleShape
                        )
                        .clickable {
                            if (rememberedUsername.isNotBlank()) {
                                username = rememberedUsername
                                isQuickUnlock = true
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Unlock Vault",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isQuickUnlock) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .background(
                            if (!isQuickUnlock) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent,
                            CircleShape
                        )
                        .clickable {
                            username = ""
                            isQuickUnlock = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Sign In",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (!isQuickUnlock) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (graph == null) {
                Text(
                    "Preview — the object graph is not wired here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (isQuickUnlock) {
                    // Panel 1: Unlock Vault (Saved Account)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        androidx.compose.material3.Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                            ),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = username.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column {
                                        Text("Account", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(username, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        username = ""
                                        isQuickUnlock = false
                                    },
                                ) {
                                    Text("Switch", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = androidx.compose.ui.graphics.Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            shadowElevation = 1.dp,
                            modifier = Modifier.bringIntoViewRequester(quickUnlockRequester)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Vault Password",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        placeholder = { Text("Enter vault password") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        visualTransformation = if (passwordVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            performUnlock()
                                        }),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = AegisIcons.Key,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                                Icon(
                                                    imageVector = if (passwordVisible) AegisIcons.EyeOff else AegisIcons.Eye,
                                                    contentDescription = "Toggle password visibility",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    scope.launch {
                                                        delay(150)
                                                        quickUnlockRequester.bringIntoView()
                                                    }
                                                }
                                            },
                                    )
                                }
                            }
                        }

                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    // Panel 2: Sign In (Username + Password)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = androidx.compose.ui.graphics.Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            shadowElevation = 1.dp,
                            modifier = Modifier.bringIntoViewRequester(signInCardRequester)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Username",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { input ->
                                            val valid = input.filter { it.isLetterOrDigit() || it == '.' }
                                            username = valid.lowercase()
                                        },
                                        placeholder = { Text("e.g. rohit.sharma") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    scope.launch {
                                                        delay(200)
                                                        scrollState.animateScrollTo(scrollState.maxValue)
                                                    }
                                                }
                                            },
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Vault Password",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        placeholder = { Text("Enter vault password") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        visualTransformation = if (passwordVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            performUnlock()
                                        }),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = AegisIcons.Key,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                                Icon(
                                                    imageVector = if (passwordVisible) AegisIcons.EyeOff else AegisIcons.Eye,
                                                    contentDescription = "Toggle password visibility",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        },
                                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    scope.launch {
                                                        delay(200)
                                                        scrollState.animateScrollTo(scrollState.maxValue)
                                                    }
                                                }
                                            },
                                    )
                                }
                            }
                        }

                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (graph != null) {
            Spacer(Modifier.height(8.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = performUnlock,
                    enabled = !busy,
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (busy) "Authenticating…" else if (isQuickUnlock) "Unlock Vault" else "Sign In & Unlock",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                if (isQuickUnlock) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            isQuickUnlock = false
                            username = ""
                            graph.clearLastUsername()
                        },
                        shape = RoundedCornerShape(100.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text(
                            text = "Log Out / Switch Account",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Don't have an account? ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Create one",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { nav.push(Screen.Register) }
                        )
                    }
                }
            }
        }
    }
}

/** The shared layout. */
@Composable
private fun AuthScaffold(
    headline: String,
    body: String,
    nav: Navigator? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (nav?.canGoBack == true) {
                IconButton(
                    onClick = nav::pop,
                    modifier = Modifier.size(36.dp).padding(end = 4.dp),
                ) {
                    Icon(
                        imageVector = AegisIcons.Back,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text(headline, style = MaterialTheme.typography.headlineMedium)
        }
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
