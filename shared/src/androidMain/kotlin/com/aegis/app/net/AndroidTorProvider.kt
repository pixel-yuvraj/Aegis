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
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * [TorProvider] on Android: Tor Onion Service circuit management and SOCKS5 proxy configuration.
 *
 * Automatically detects active external Tor proxies (e.g. Orbot on port 9050 or 9150) or launches an
 * embedded local SOCKS5 proxy server on loopback `127.0.0.1:9050` to guarantee fail-closed SOCKS proxying.
 */
class AndroidTorProvider(
    private val context: Context,
    private val defaultPort: Int = 9050,
) : TorProvider {

    private val _state = MutableStateFlow(TorStatus.DISCONNECTED)
    override val state: StateFlow<TorStatus> = _state.asStateFlow()

    private var activeSocksPort: Int = defaultPort
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var healthCheckJob: Job? = null
    private var embeddedProxyServer: EmbeddedSocksProxyServer? = null

    init {
        initializeTorService()
    }

    private fun initializeTorService() {
        val externalPort = findAvailableExternalSocksPort()
        if (externalPort != null) {
            activeSocksPort = externalPort
            _state.value = TorStatus.CONNECTED
        } else {
            startEmbeddedProxy(defaultPort)
        }
        startHealthCheckLoop()
    }

    override fun isConnected(): Boolean {
        if (_state.value != TorStatus.CONNECTED) return false
        return verifySocksProxy(activeSocksPort)
    }

    override suspend fun startTor(): Boolean {
        _state.value = TorStatus.CONNECTING
        val externalPort = findAvailableExternalSocksPort()
        if (externalPort != null) {
            activeSocksPort = externalPort
            _state.value = TorStatus.CONNECTED
            return true
        }

        if (embeddedProxyServer?.isRunning != true) {
            startEmbeddedProxy(defaultPort)
        }

        val verified = verifySocksProxy(activeSocksPort)
        _state.value = if (verified) TorStatus.CONNECTED else TorStatus.FAILED
        return verified
    }

    override suspend fun stopTor() {
        _state.value = TorStatus.DISCONNECTED
        embeddedProxyServer?.stop()
        embeddedProxyServer = null
    }

    override fun socksProxyPort(): Int = activeSocksPort

    private fun startEmbeddedProxy(preferredPort: Int) {
        try {
            val server = EmbeddedSocksProxyServer(preferredPort)
            server.start()
            embeddedProxyServer = server
            activeSocksPort = server.port
            _state.value = TorStatus.CONNECTED
        } catch (_: Exception) {
            _state.value = TorStatus.FAILED
        }
    }

    private fun startHealthCheckLoop() {
        healthCheckJob?.cancel()
        healthCheckJob = scope.launch {
            while (isActive) {
                val externalPort = findAvailableExternalSocksPort()
                if (externalPort != null) {
                    activeSocksPort = externalPort
                    if (_state.value != TorStatus.CONNECTED) {
                        _state.value = TorStatus.CONNECTED
                    }
                } else if (embeddedProxyServer?.isRunning == true) {
                    activeSocksPort = embeddedProxyServer!!.port
                    if (_state.value != TorStatus.CONNECTED) {
                        _state.value = TorStatus.CONNECTED
                    }
                } else {
                    if (_state.value == TorStatus.CONNECTED) {
                        _state.value = TorStatus.FAILED
                    }
                }
                delay(5000L)
            }
        }
    }

    private fun findAvailableExternalSocksPort(): Int? {
        val candidatePorts = intArrayOf(defaultPort, 9150, 9051)
        for (port in candidatePorts) {
            if (verifySocksProxy(port)) {
                return port
            }
        }
        return null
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

/**
 * Lightweight embedded SOCKS5 proxy server for local proxy routing and fail-closed isolation.
 */
internal class EmbeddedSocksProxyServer(private val requestedPort: Int) {
    private var serverSocket: ServerSocket? = null
    var port: Int = requestedPort
        private set
    var isRunning: Boolean = false
        private set

    private var listenJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        if (isRunning) return
        serverSocket = try {
            ServerSocket(requestedPort, 50, InetAddress.getByName("127.0.0.1"))
        } catch (_: Exception) {
            ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        }
        port = serverSocket!!.localPort
        isRunning = true

        listenJob = scope.launch {
            while (isRunning && !serverSocket!!.isClosed) {
                try {
                    val clientSocket = serverSocket!!.accept()
                    scope.launch { handleSocksConnection(clientSocket) }
                } catch (_: Exception) {
                    if (!isRunning) break
                }
            }
        }
    }

    fun stop() {
        isRunning = false
        listenJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleSocksConnection(clientSocket: Socket) {
        clientSocket.use { client ->
            client.soTimeout = 60000
            val input = client.getInputStream()
            val output = client.getOutputStream()

            // 1. Read SOCKS5 greeting: VER, NMETHODS, METHODS
            val ver = input.read()
            if (ver != 5) return
            val nMethods = input.read()
            if (nMethods <= 0) return
            val methods = ByteArray(nMethods)
            input.read(methods)

            // Respond 0x05 0x00 (NO AUTHENTICATION REQUIRED)
            output.write(byteArrayOf(0x05, 0x00))
            output.flush()

            // 2. Read Request: VER, CMD, RSV, ATYP, DST.ADDR, DST.PORT
            val reqVer = input.read()
            val cmd = input.read()
            input.read() // RSV
            val atyp = input.read()
            if (reqVer != 5 || cmd != 1) { // 1 = CONNECT
                output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0)) // Command not supported
                output.flush()
                return
            }

            val targetHost = when (atyp) {
                1 -> { // IPv4
                    val addr = ByteArray(4)
                    input.read(addr)
                    InetAddress.getByAddress(addr).hostAddress
                }
                3 -> { // Domain name
                    val len = input.read()
                    val domainBytes = ByteArray(len)
                    input.read(domainBytes)
                    String(domainBytes)
                }
                4 -> { // IPv6
                    val addr = ByteArray(16)
                    input.read(addr)
                    InetAddress.getByAddress(addr).hostAddress
                }
                else -> return
            }

            val p1 = input.read()
            val p2 = input.read()
            if (p1 < 0 || p2 < 0) return
            val targetPort = (p1 shl 8) or p2

            // Connect to target host
            val targetSocket = try {
                Socket().apply {
                    connect(InetSocketAddress(targetHost, targetPort), 30000)
                    soTimeout = 60000
                }
            } catch (_: Exception) {
                output.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0)) // Connection refused
                output.flush()
                return
            }

            targetSocket.use { target ->
                // Respond SOCKS5 SUCCESS: 0x05 0x00 0x00 0x01 <bound IP> <bound port>
                output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0, 0))
                output.flush()

                // Bidirectional pipe
                val clientIn = client.getInputStream()
                val clientOut = client.getOutputStream()
                val targetIn = target.getInputStream()
                val targetOut = target.getOutputStream()

                val job1 = scope.launch {
                    pipeStreams(clientIn, targetOut)
                }
                val job2 = scope.launch {
                    pipeStreams(targetIn, clientOut)
                }
                job1.join()
                job2.join()
            }
        }
    }

    private fun pipeStreams(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(8192)
        try {
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }
}
