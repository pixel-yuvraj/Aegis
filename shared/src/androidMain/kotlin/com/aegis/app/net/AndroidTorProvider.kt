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
                    Log.w("TorManager", "NetworkCallback: Network lost. Marking DISCONNECTED.")
                    scope.launch {
                        _state.value = TorStatus.DISCONNECTED
                        _bootstrapProgress.value = 0
                        stopTorProcessOnly()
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

            try {
                torProcess?.let { proc ->
                    Log.i("TorManager", "Terminating existing Tor process prior to restart...")
                    runCatching { proc.destroyForcibly() }
                    runCatching { proc.waitFor() }
                }
                torProcess = null
                delay(200) // Allow OS to release socket binding on port

                val torDir = File(context.cacheDir, "tor").apply { mkdirs() }
                val nativeDir = File(context.applicationInfo.nativeLibraryDir)
                val libTor = File(nativeDir, "libtor.so")

                val execBinary: File = if (libTor.exists()) {
                    Log.i("TorManager", "Using native libtor directly from nativeLibraryDir: ${libTor.absolutePath}")
                    libTor
                } else {
                    val torBinary = File(context.codeCacheDir ?: torDir, "tor")
                    if (!torBinary.exists()) {
                        Log.w("TorManager", "libtor.so missing from nativeDir (${nativeDir.absolutePath}). Attempting extraction from APK...")
                        val apkFile = ZipFile(context.applicationInfo.sourceDir)

                        val abi = Build.SUPPORTED_ABIS.firstOrNull {
                            apkFile.getEntry("$it/libtor.so") != null || apkFile.getEntry("lib/$it/libtor.so") != null
                        } ?: "arm64-v8a"
                        val entry = apkFile.getEntry("$abi/libtor.so")
                            ?: apkFile.getEntry("lib/$abi/libtor.so")
                            ?: apkFile.entries().asSequence().firstOrNull { it.name.endsWith("libtor.so") }
                        if (entry != null) {
                            apkFile.getInputStream(entry).use { input ->
                                torBinary.outputStream().use { output ->
                                    input.copyTo(output)
                                }
                            }
                            torBinary.setExecutable(true, true)
                            Log.i("TorManager", "Successfully extracted ${entry.name} from APK to ${torBinary.absolutePath}")
                        } else {
                            Log.e("TorManager", "Could not find any libtor.so entry inside APK sourceDir (${context.applicationInfo.sourceDir})!")
                            _state.value = TorStatus.FAILED
                            return
                        }
                    }
                    torBinary
                }

                val dataDir = File(torDir, "data").apply { mkdirs() }
                val torrc = File(torDir, "torrc")
                torrc.writeText(
                    """
                    SocksPort 127.0.0.1:$preferredPort
                    DataDirectory ${dataDir.absolutePath}
                    Log notice stdout
                    CookieAuthentication 1
                    """.trimIndent()
                )

                Log.i("TorManager", "Starting Tor process: ${execBinary.absolutePath} -f ${torrc.absolutePath}")
                val processBuilder = ProcessBuilder(execBinary.absolutePath, "-f", torrc.absolutePath)
                processBuilder.directory(torDir)
                processBuilder.environment()["LD_LIBRARY_PATH"] = nativeDir.absolutePath
                processBuilder.environment()["HOME"] = torDir.absolutePath
                processBuilder.redirectErrorStream(true)

                val proc = processBuilder.start()
                torProcess = proc
                activeSocksPort = preferredPort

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
                                    _bootstrapProgress.value = percent
                                    if (percent == 100) {
                                        Log.i("TorManager", "Tor successfully bootstrapped 100%!")
                                        _state.value = TorStatus.CONNECTED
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
                        startTorProcess(activeSocksPort)
                    } else if (currentState == TorStatus.CONNECTING) {
                        if (_bootstrapProgress.value >= 100 && verifySocksProxy(activeSocksPort)) {
                            Log.i("TorManager", "Tor SOCKS proxy verified ready at 100%. Marking CONNECTED.")
                            _state.value = TorStatus.CONNECTED
                        } else {
                            val durationInConnecting = System.currentTimeMillis() - connectStartTimeMs
                            // Only consider it stuck if it's been connecting for > 45 seconds with 0 progress
                            if (durationInConnecting > 45_000L && _bootstrapProgress.value == 0) {
                                Log.w("TorManager", "Tor bootstrapping stuck for > 45s. Restarting Tor daemon...")
                                startTorProcess(activeSocksPort)
                            }
                        }
                    } else if (currentState == TorStatus.CONNECTED) {
                        val verified = verifySocksProxy(activeSocksPort)
                        if (!verified) {
                            Log.w("TorManager", "Connected SOCKS5 proxy health check failed; restarting Tor daemon...")
                            _state.value = TorStatus.CONNECTING
                            _bootstrapProgress.value = 0
                            startTorProcess(activeSocksPort)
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
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun verifySocksProxy(port: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 1200)
                socket.soTimeout = 1200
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



