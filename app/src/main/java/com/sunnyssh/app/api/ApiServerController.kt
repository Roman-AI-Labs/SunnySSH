package com.sunnyssh.app.api

import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.core.ServerState
import com.sunnyssh.app.core.TailscaleAddress
import com.sunnyssh.app.data.AuditLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress

/**
 * Owns the Tailscale-only HTTP server lifecycle. [sync] is idempotent: it
 * starts, keeps, restarts or stops the server based on token, port and
 * Tailscale address. It never falls back to loopback/LAN/wildcard binding.
 */
class ApiServerController(
    private val gateway: Gateway,
    private val tokenConfigured: () -> Boolean,
    private val tokenVerifier: (String?) -> Boolean,
    private val settingsProvider: () -> AppSettings,
    private val auditLog: AuditLog,
    private val resolver: () -> InetAddress? = { TailscaleAddress.find() },
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _state = MutableStateFlow(ServerState(port = settingsProvider().apiPort))
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private var server: TailscaleHttpServer? = null
    private var boundIp: String? = null
    private var boundPort: Int? = null
    private val rateLimiter = SlidingWindowRateLimiter(clock)

    @Synchronized
    fun sync(): ServerState {
        val cfg = settingsProvider()
        if (!tokenConfigured()) {
            stopInternal()
            _state.value = ServerState(
                phase = ServerPhase.ERROR,
                tailscaleIp = null,
                port = cfg.apiPort,
                error = "No API token generated. Open Settings → Access token to generate one.",
                startedAtMillis = null
            )
            return _state.value
        }
        if (cfg.apiPort !in 1024..65535) {
            stopInternal()
            _state.value = ServerState(
                phase = ServerPhase.ERROR,
                tailscaleIp = null,
                port = cfg.apiPort,
                error = "API port must be between 1024 and 65535.",
                startedAtMillis = null
            )
            return _state.value
        }
        val address = try {
            resolver()
        } catch (_: Exception) {
            null
        }
        if (address == null) {
            stopInternal()
            _state.value = ServerState(
                phase = ServerPhase.WAITING_FOR_TAILSCALE,
                tailscaleIp = null,
                port = cfg.apiPort,
                error = null,
                startedAtMillis = null
            )
            return _state.value
        }
        if (!TailscaleAddress.isTailscale(address)) {
            stopInternal()
            _state.value = ServerState(
                phase = ServerPhase.ERROR,
                tailscaleIp = null,
                port = cfg.apiPort,
                error = "Refusing to bind non-Tailscale address ${address.hostAddress}. Only 100.64.0.0/10 is allowed.",
                startedAtMillis = null
            )
            return _state.value
        }
        val ip = address.hostAddress ?: run {
            stopInternal()
            _state.value = ServerState(ServerPhase.ERROR, null, cfg.apiPort, "Tailscale address has no host address.", null)
            return _state.value
        }
        if (server != null && boundIp == ip && boundPort == cfg.apiPort) {
            return _state.value
        }
        stopInternal()
        return try {
            val router = ApiRouter(
                tokenVerifier = tokenVerifier,
                settingsProvider = settingsProvider,
                gateway = gateway,
                auditLog = auditLog,
                serverInfoProvider = {
                    val s = _state.value
                    ServerInfo(s.tailscaleIp, s.port, s.phase == ServerPhase.RUNNING)
                },
                rateLimiter = rateLimiter,
                clock = clock
            )
            val newServer = TailscaleHttpServer(
                bindAddress = address,
                port = cfg.apiPort,
                handler = router::handle,
                clock = clock,
                parseErrorAuditor = { remoteIp, status, message ->
                    auditLog.append(
                        endpoint = "UNKNOWN /",
                        method = "UNKNOWN",
                        path = "/",
                        scope = "http",
                        source = "anonymous@$remoteIp",
                        remoteIp = remoteIp,
                        status = status,
                        result = "$status parse_error",
                        detail = message.take(200),
                        durationMs = 0L
                    )
                }
            )
            newServer.start()
            server = newServer
            boundIp = ip
            boundPort = cfg.apiPort
            _state.value = ServerState(
                phase = ServerPhase.RUNNING,
                tailscaleIp = ip,
                port = cfg.apiPort,
                error = null,
                startedAtMillis = clock()
            )
            _state.value
        } catch (e: Exception) {
            stopInternal()
            _state.value = ServerState(
                phase = ServerPhase.ERROR,
                tailscaleIp = ip,
                port = cfg.apiPort,
                error = "Could not bind ${ip}:${cfg.apiPort}: ${e.message ?: "bind error"}",
                startedAtMillis = null
            )
            _state.value
        }
    }

    @Synchronized
    fun stop() {
        stopInternal()
        _state.value = ServerState(
            phase = ServerPhase.STOPPED,
            tailscaleIp = null,
            port = settingsProvider().apiPort,
            error = null,
            startedAtMillis = null
        )
    }

    private fun stopInternal() {
        try {
            server?.stop()
        } catch (_: Exception) {
        }
        server = null
        boundIp = null
        boundPort = null
    }
}
