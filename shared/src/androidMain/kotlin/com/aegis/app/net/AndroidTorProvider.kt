package com.aegis.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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

    init {
        initializeTorService()
    }

    private fun initializeTorService() {
        scope.launch {
            startTorProcess(defaultPort)
            startHealthCheckLoop()
        }
    }

    override fun isConnected(): Boolean {
        if (_state.value != TorStatus.CONNECTED || _bootstrapProgress.value < 100) return false
        return verifySocksProxy(activeSocksPort)
    }

    override suspend fun startTor(): Boolean {
        if (_state.value == TorStatus.CONNECTED && _bootstrapProgress.value == 100 && verifySocksProxy(activeSocksPort)) {
            return true
        }
        _state.value = TorStatus.CONNECTING
        _bootstrapProgress.value = 0
        startTorProcess(defaultPort)

        var attempts = 0
        while (attempts < 30) {
            if (_state.value == TorStatus.CONNECTED && _bootstrapProgress.value == 100) {
                return true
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
        _state.value = TorStatus.DISCONNECTED
        healthCheckJob?.cancel()
        torProcess?.destroy()
        torProcess = null
    }

    override fun socksProxyPort(): Int = activeSocksPort

    private suspend fun startTorProcess(preferredPort: Int) {
        try {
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
                    
                    val entries = apkFile.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (e.name.contains("tor", ignoreCase = true)) {
                            Log.d("TorManager", "APK entry containing 'tor': ${e.name}")
                        }
                    }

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

            torProcess?.destroy()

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
            scope.launch(Dispatchers.IO) {
                try {
                    val scanner = Scanner(proc.inputStream)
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
                    val exitVal = runCatching { proc.exitValue() }.getOrNull()
                    Log.w("TorManager", "Tor process stream closed. Exit value: $exitVal")
                    if (_state.value != TorStatus.CONNECTED) {
                        _state.value = TorStatus.FAILED
                    }
                } catch (e: Exception) {
                    Log.e("TorManager", "Scanner crashed reading Tor output", e)
                }
            }
        } catch (e: Exception) {
            Log.e("TorManager", "Failed to initialize or start Tor process", e)
            _state.value = TorStatus.FAILED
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
                    }
                } else {
                    if (_state.value == TorStatus.DISCONNECTED || _state.value == TorStatus.FAILED || torProcess == null || !torProcess!!.isAlive) {
                        Log.i("TorManager", "Network reconnected / idle wakeup! Restarting Tor daemon...")
                        _state.value = TorStatus.CONNECTING
                        _bootstrapProgress.value = 0
                        startTorProcess(activeSocksPort)
                    } else {
                        val verified = verifySocksProxy(activeSocksPort)
                        if (verified && _bootstrapProgress.value == 100) {
                            if (_state.value != TorStatus.CONNECTED) {
                                _state.value = TorStatus.CONNECTED
                            }
                        } else if (!verified && _bootstrapProgress.value == 0) {
                            Log.w("TorManager", "SOCKS5 proxy health check failed; restarting Tor daemon...")
                            _state.value = TorStatus.CONNECTING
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

