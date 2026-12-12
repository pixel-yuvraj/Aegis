package com.aegis.app.net

import android.content.Context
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
import android.os.Build

/**
 * [TorProvider] on Android: Tor Onion Service circuit management and SOCKS5 proxy configuration.
 *
 * Automatically extracts the Tor binary from native libraries and runs it as a background process.
 */
class AndroidTorProvider(
    private val context: Context,
    private val defaultPort: Int = 9050,
) : TorProvider {

    private val _state = MutableStateFlow(TorStatus.DISCONNECTED)
    override val state: StateFlow<TorStatus> = _state.asStateFlow()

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
        if (_state.value != TorStatus.CONNECTED) return false
        return verifySocksProxy(activeSocksPort)
    }

    override suspend fun startTor(): Boolean {
        _state.value = TorStatus.CONNECTING
        
        if (torProcess == null || !torProcess!!.isAlive) {
            startTorProcess(defaultPort)
        }

        var attempts = 0
        while (attempts < 10) {
            if (verifySocksProxy(activeSocksPort)) {
                _state.value = TorStatus.CONNECTED
                return true
            }
            delay(1000)
            attempts++
        }
        
        _state.value = TorStatus.FAILED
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
            val torBinary = File(torDir, "tor")
            
            // Extract Tor binary if needed
            // Production App Bundles (AAB) with extractNativeLibs="false" will NOT have libtor.so in nativeLibraryDir.
            // We must extract it from the APK zip file directly if it's missing from the file system.
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val libTor = File(nativeDir, "libtor.so")
            
            if (!torBinary.exists()) {
                if (libTor.exists()) {
                    libTor.copyTo(torBinary, overwrite = true)
                } else {
                    // Extract from APK
                    val apkFile = ZipFile(context.applicationInfo.sourceDir)
                    val abi = Build.SUPPORTED_ABIS.firstOrNull { apkFile.getEntry("lib/$it/libtor.so") != null } 
                        ?: "arm64-v8a"
                    val entry = apkFile.getEntry("lib/$abi/libtor.so")
                    if (entry != null) {
                        apkFile.getInputStream(entry).use { input ->
                            torBinary.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    } else {
                        _state.value = TorStatus.FAILED
                        return
                    }
                }
                torBinary.setExecutable(true, true)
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
            
            val processBuilder = ProcessBuilder(torBinary.absolutePath, "-f", torrc.absolutePath)
            processBuilder.directory(torDir)
            processBuilder.redirectErrorStream(true)
            
            torProcess = processBuilder.start()
            activeSocksPort = preferredPort
            
            // Monitor logs to detect when Tor is bootstrapped
            scope.launch(Dispatchers.IO) {
                try {
                    val scanner = Scanner(torProcess!!.inputStream)
                    while (scanner.hasNextLine()) {
                        val line = scanner.nextLine()
                        if (line.contains("Bootstrapped 100%")) {
                            _state.value = TorStatus.CONNECTED
                        }
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            _state.value = TorStatus.FAILED
        }
    }

    private fun startHealthCheckLoop() {
        healthCheckJob?.cancel()
        healthCheckJob = scope.launch {
            while (isActive) {
                val verified = verifySocksProxy(activeSocksPort)
                if (verified && _state.value != TorStatus.CONNECTED) {
                    _state.value = TorStatus.CONNECTED
                } else if (!verified && _state.value == TorStatus.CONNECTED) {
                    _state.value = TorStatus.FAILED
                }
                delay(5000L)
            }
        }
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
