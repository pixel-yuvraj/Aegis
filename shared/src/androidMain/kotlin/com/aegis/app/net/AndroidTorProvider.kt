package com.aegis.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Scanner
import java.util.zip.ZipFile

/**
 * [TorProvider] on Android: Tor Onion Service circuit management and SOCKS5 proxy configuration.
 *
 * Automatically manages and executes the native Tor binary directly from [Context.getApplicationInfo.nativeLibraryDir]
 * to comply with Android 10+ (API 29+) W^X security rules.
 */
class AndroidTorProvider(
    private val context: Context,
    private val defaultPort: Int = 9050,
) : TorProvider {

    private val _state = MutableStateFlow(TorStatus.DISCONNECTED)
    override val state: StateFlow<TorStatus> = _state.asStateFlow()

    private val _bootstrapProgress = MutableStateFlow(0)
    override val bootstrapProgress: StateFlow<Int> = _bootstrapProgress.asStateFlow()

    private var activeSocksPort: Int = defaultPort
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var torProcess: Process? = null
    private var healthCheckJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val processMutex = Mutex()
    private var connectStartTimeMs: Long = 0L
    private var lastProgressTimeMs: Long = 0L

    init {
        initializeTorService()
    }

    private fun initializeTorService() {
        registerNetworkCallback()
        scope.launch {
            if (isNetworkAvailable(context)) {
                startTorProcess(defaultPort)
            }
            startHealthCheckLoop()
        }
    }

    @Suppress("MissingPermission")
    private fun registerNetworkCallback() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Log.i("TorManager", "NetworkCallback: Network available.")
                    scope.launch {
                        if (_state.value == TorStatus.DISCONNECTED || _state.value == TorStatus.FAILED || torProcess == null || !torProcess!!.isAlive) {
                            startTor()
                        }
                    }
                }

                override fun onLost(network: Network) {
                    Log.w("TorManager", "NetworkCallback: Network $network lost.")
                    scope.launch {
                        if (!isNetworkAvailable(context)) {
                            Log.w("TorManager", "All networks lost. Marking DISCONNECTED and killing Tor.")
                            _state.value = TorStatus.DISCONNECTED
                            _bootstrapProgress.value = 0
                            stopTorProcessOnly()
                        } else {
                            Log.i("TorManager", "A network interface was lost, but internet is still available on another interface. Letting Tor self-recover.")
                        }
                    }
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.e("TorManager", "Failed to register NetworkCallback", e)
        }
    }

    override fun isConnected(): Boolean {
        if (_state.value != TorStatus.CONNECTED || _bootstrapProgress.value < 100) return false
        return verifySocksProxy(activeSocksPort)
    }

    override suspend fun startTor(): Boolean {
        if (!isNetworkAvailable(context)) {
            _state.value = TorStatus.DISCONNECTED
            _bootstrapProgress.value = 0
            return false
        }

        if (_state.value == TorStatus.CONNECTED && _bootstrapProgress.value == 100 && verifySocksProxy(activeSocksPort)) {
            return true
        }

        if (_state.value != TorStatus.CONNECTING) {
            startTorProcess(activeSocksPort)
        }

        var attempts = 0
        while (attempts < 45) {
            if (_state.value == TorStatus.CONNECTED && _bootstrapProgress.value == 100) {
                return true
            }
            if (_state.value == TorStatus.FAILED || _state.value == TorStatus.DISCONNECTED) {
                return false
            }
            delay(1000)
            attempts++
        }

        if (_state.value != TorStatus.CONNECTED) {
            _state.value = TorStatus.FAILED
        }
        return false
    }

    override suspend fun stopTor() {
        healthCheckJob?.cancel()
        unregisterNetworkCallback()
        _state.value = TorStatus.DISCONNECTED
        _bootstrapProgress.value = 0
        stopTorProcessOnly()
    }

    private suspend fun stopTorProcessOnly() {
        processMutex.withLock {
            torProcess?.let { proc ->
                runCatching { proc.destroyForcibly() }
                runCatching { proc.waitFor() }
            }
            torProcess = null
        }
    }

    private fun unregisterNetworkCallback() {
        try {
            networkCallback?.let { cb ->
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
            networkCallback = null
        } catch (e: Exception) {
            Log.e("TorManager", "Failed to unregister NetworkCallback", e)
        }
    }

    override fun socksProxyPort(): Int = activeSocksPort

    private suspend fun startTorProcess(preferredPort: Int) {
        processMutex.withLock {
            if (_state.value == TorStatus.CONNECTED && _bootstrapProgress.value == 100 && torProcess?.isAlive == true && verifySocksProxy(preferredPort)) {
                Log.d("TorManager", "Tor is already connected and SOCKS proxy is responsive. Skipping restart.")
                return
            }

            if (_state.value == TorStatus.CONNECTING && torProcess?.isAlive == true) {
                Log.d("TorManager", "Tor is already bootstrapping. Skipping duplicate restart.")
                return
            }

            _state.value = TorStatus.CONNECTING
            _bootstrapProgress.value = 0
            connectStartTimeMs = System.currentTimeMillis()
            lastProgressTimeMs = connectStartTimeMs

            try {
                torProcess?.let { proc ->
                    Log.i("TorManager", "Terminating existing Tor process prior to restart...")
                    runCatching { proc.destroyForcibly() }
                    runCatching { proc.waitFor() }
                }
                torProcess = null
                delay(200) // Allow OS to release socket binding on port

                val torDir = File(context.cacheDir, "tor").apply { mkdirs() }
                torDir.setReadable(true, true)
                torDir.setWritable(true, true)
                torDir.setExecutable(true, true)

                val nativeDir = File(context.applicationInfo.nativeLibraryDir)
                val libTor = File(nativeDir, "libtor.so")
                
                val execBinary = if (libTor.exists()) {
                    Log.i("TorManager", "Using libtor.so directly from nativeLibraryDir: ${libTor.absolutePath}")
                    libTor
                } else {
                    Log.w("TorManager", "libtor.so missing from nativeDir (${nativeDir.absolutePath}). Extracting from APK...")
                    val extractedBinary = File(context.codeCacheDir ?: torDir, "tor_exec")
                    val apkFile = ZipFile(context.applicationInfo.sourceDir)
                    val abi = Build.SUPPORTED_ABIS.firstOrNull {
                        apkFile.getEntry("$it/libtor.so") != null || apkFile.getEntry("lib/$it/libtor.so") != null
                    } ?: "arm64-v8a"
                    val entry = apkFile.getEntry("$abi/libtor.so")
                        ?: apkFile.getEntry("lib/$abi/libtor.so")
                        ?: apkFile.entries().asSequence().firstOrNull { it.name.endsWith("libtor.so") }
                    
                    if (entry != null) {
                        if (!extractedBinary.exists() || extractedBinary.length() != entry.size) {
                            apkFile.getInputStream(entry).use { input ->
                                extractedBinary.outputStream().use { output ->
                                    input.copyTo(output)
                                }
                            }
                        }
                    } else {
                        Log.e("TorManager", "Could not find any libtor.so entry inside APK sourceDir (${context.applicationInfo.sourceDir})!")
                        _state.value = TorStatus.FAILED
                        return@withLock
                    }
                    
                    extractedBinary.setReadable(true, true)
                    extractedBinary.setWritable(true, true)
                    extractedBinary.setExecutable(true, false)
                    if (!extractedBinary.canExecute()) {
                        extractedBinary.setExecutable(true, true)
                    }
                    extractedBinary
                }

                if (!execBinary.canExecute()) {
                    Log.w("TorManager", "Executable binary does not have execute permission. Attempting to set: ${execBinary.absolutePath}")
                    execBinary.setExecutable(true, false) || execBinary.setExecutable(true, true)
                }
                
                Log.i("TorManager", "Executable binary prepared at ${execBinary.absolutePath} (canExecute=${execBinary.canExecute()})")

                val dataDir = File(torDir, "data").apply { mkdirs() }
                dataDir.setReadable(true, true)
                dataDir.setWritable(true, true)
                dataDir.setExecutable(true, true)

                // Delete lock file to prevent "Tor is already running" errors after a crash.
                // We DO NOT delete the entire data directory because Tor needs to cache the 
                // network consensus and guard node keys. Deleting them forces a massive download 
                // on every restart, causing huge bootstrap delays and timeouts on mobile networks.
                val lockFile = File(dataDir, "lock")
                if (lockFile.exists()) {
                    runCatching { lockFile.delete() }
                }

                // Check if preferred port is available, otherwise pick a free one
                var actualPort = preferredPort
                try {
                    java.net.ServerSocket(actualPort).close()
                } catch (_: Exception) {
                    try {
                        val serverSocket = java.net.ServerSocket(0)
                        actualPort = serverSocket.localPort
                        serverSocket.close()
                    } catch (_: Exception) {
                        Log.w("TorManager", "Could not find a free port dynamically. Using preferredPort: $preferredPort")
                    }
                }
                
                val torrc = File(torDir, "torrc")
                torrc.writeText(
                    """
                    SocksPort 127.0.0.1:$actualPort
                    DataDirectory ${dataDir.absolutePath}
                    ClientOnly 1
                    Log notice stdout
                    """.trimIndent()
                )

                Log.i("TorManager", "Starting Tor process: ${execBinary.absolutePath} -f ${torrc.absolutePath} on port $actualPort")
                val processBuilder = ProcessBuilder(execBinary.absolutePath, "-f", torrc.absolutePath)
                processBuilder.directory(torDir)
                processBuilder.environment()["LD_LIBRARY_PATH"] = nativeDir.absolutePath
                processBuilder.environment()["HOME"] = torDir.absolutePath
                processBuilder.redirectErrorStream(true)

                val proc = processBuilder.start()
                torProcess = proc
                activeSocksPort = actualPort

                // Monitor logs to detect when Tor is bootstrapped
                val launchedProc = proc
                scope.launch(Dispatchers.IO) {
                    try {
                        val scanner = Scanner(launchedProc.inputStream)
                        while (scanner.hasNextLine()) {
                            val line = scanner.nextLine()
                            Log.d("TorManager", line)
                            if (line.contains("Bootstrapped ")) {
                                val match = Regex("""Bootstrapped (\d+)%""").find(line)
                                if (match != null) {
                                    val percent = match.groupValues[1].toIntOrNull() ?: 0
                                    if (percent != _bootstrapProgress.value) {
                                        _bootstrapProgress.value = percent
                                        lastProgressTimeMs = System.currentTimeMillis()
                                        if (percent == 100) {
                                            Log.i("TorManager", "Tor successfully bootstrapped 100%!")
                                            _state.value = TorStatus.CONNECTED
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("TorManager", "Scanner error reading Tor output", e)
                    } finally {
                        // CRITICAL FIX: Only update state to FAILED if this specific process instance is STILL the active process
                        if (torProcess === launchedProc) {
                            val exitVal = runCatching { launchedProc.exitValue() }.getOrNull()
                            Log.w("TorManager", "Tor process stream closed. Exit value: $exitVal")
                            if (_state.value != TorStatus.CONNECTED) {
                                _state.value = TorStatus.FAILED
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("TorManager", "Failed to initialize or start Tor process", e)
                _state.value = TorStatus.FAILED
            }
        }
    }

    private var consecutiveFailedHealthChecks = 0

    private fun startHealthCheckLoop() {
        healthCheckJob?.cancel()
        healthCheckJob = scope.launch {
            while (isActive) {
                val hasInternet = isNetworkAvailable(context)
                if (!hasInternet) {
                    if (_state.value != TorStatus.DISCONNECTED) {
                        Log.w("TorManager", "No network connection. Setting status to DISCONNECTED.")
                        _state.value = TorStatus.DISCONNECTED
                        _bootstrapProgress.value = 0
                        stopTorProcessOnly()
                    }
                } else {
                    val currentState = _state.value
                    if (currentState == TorStatus.DISCONNECTED || currentState == TorStatus.FAILED || torProcess == null || !torProcess!!.isAlive) {
                        Log.i("TorManager", "Network connected / process down. Restarting Tor daemon...")
                        consecutiveFailedHealthChecks = 0
                        startTorProcess(activeSocksPort)
                    } else if (currentState == TorStatus.CONNECTING) {
                        if (_bootstrapProgress.value >= 100 && verifySocksProxy(activeSocksPort)) {
                            Log.i("TorManager", "Tor SOCKS proxy verified ready at 100%. Marking CONNECTED.")
                            _state.value = TorStatus.CONNECTED
                            consecutiveFailedHealthChecks = 0
                        } else {
                            val durationSinceLastProgress = System.currentTimeMillis() - lastProgressTimeMs
                            if (durationSinceLastProgress > 120_000L) {
                                Log.w("TorManager", "Tor bootstrapping stalled at ${_bootstrapProgress.value}% for > 120s. Restarting Tor daemon...")
                                startTorProcess(activeSocksPort)
                            }
                        }
                    } else if (currentState == TorStatus.CONNECTED) {
                        val verified = verifySocksProxy(activeSocksPort)
                        if (!verified) {
                            consecutiveFailedHealthChecks++
                            Log.w("TorManager", "Connected SOCKS5 proxy health check failed ($consecutiveFailedHealthChecks/3)...")
                            if (consecutiveFailedHealthChecks >= 3) {
                                Log.e("TorManager", "Persistent SOCKS5 health check failures. Restarting Tor daemon...")
                                consecutiveFailedHealthChecks = 0
                                _state.value = TorStatus.CONNECTING
                                startTorProcess(activeSocksPort)
                            }
                        } else {
                            consecutiveFailedHealthChecks = 0
                        }
                    }
                }
                delay(3000L)
            }
        }
    }

    @Suppress("MissingPermission")
    private fun isNetworkAvailable(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val network = cm.activeNetwork ?: return cm.activeNetworkInfo?.isConnected == true
                val capabilities = cm.getNetworkCapabilities(network) ?: return cm.activeNetworkInfo?.isConnected == true
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnected == true
            }
        }.getOrDefault(true)
    }

    private fun verifySocksProxy(port: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 2500)
                socket.soTimeout = 2500
                val out: OutputStream = socket.getOutputStream()
                val input: InputStream = socket.getInputStream()
                // Send SOCKS5 greeting: Version 5, 1 method (No Auth)
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val response = ByteArray(2)
                val read = input.read(response)
                read == 2 && response[0] == 0x05.toByte() && response[1] == 0x00.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }
}



