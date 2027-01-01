package com.sunnyssh.app

import android.app.Application
import android.os.Build
import com.sunnyssh.app.api.ApiServerController
import com.sunnyssh.app.core.DeviceInfo
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.data.AuditLog
import com.sunnyssh.app.data.ConnectorRepository
import com.sunnyssh.app.data.DiscoveryRepository
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.SettingsStore
import com.sunnyssh.app.data.VaultRepository
import com.sunnyssh.app.integration.GatewayService
import com.sunnyssh.app.integration.HostHealthService
import com.sunnyssh.app.integration.JschSshExecutor
import com.sunnyssh.app.integration.OkHttpConnectorExecutor
import com.sunnyssh.app.security.AndroidKeystoreVault
import com.sunnyssh.app.security.SharedPreferencesTokenMetadataStore
import com.sunnyssh.app.security.TokenManager
import com.sunnyssh.app.service.SunnySshService
import java.io.File

class SunnySshApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Application-scoped dependency container. */
class AppContainer(context: Application) {
    private val appContext = context.applicationContext

    val settingsStore = SettingsStore(appContext)
    private val keystoreVault = AndroidKeystoreVault(appContext)
    val tokenManager = TokenManager(keystoreVault, SharedPreferencesTokenMetadataStore(appContext))
    val auditLog = AuditLog(File(appContext.filesDir, "audit_log.jsonl"))
    val vault = VaultRepository(keystoreVault, File(appContext.filesDir, "vault_meta.json"))
    val hosts = HostRepository(File(appContext.filesDir, "hosts.json"))
    val connectors = ConnectorRepository(File(appContext.filesDir, "connectors.json"))
    val sshExecutor = JschSshExecutor()
    val connectorExecutor = OkHttpConnectorExecutor()
    val discovery = DiscoveryRepository(appContext, vault, settingsStore, hosts)
    val hostHealth = HostHealthService(hosts, vault, sshExecutor, auditLog)

    val gateway = GatewayService(
        settingsProvider = { settingsStore.value },
        vault = vault,
        hosts = hosts,
        connectors = connectors,
        sshExecutor = sshExecutor,
        connectorExecutor = connectorExecutor,
        discoveredHostsProvider = { discovery.scan.value.hosts },
        auditCountProvider = { auditLog.count() },
        deviceInfo = {
            DeviceInfo(
                model = Build.MODEL ?: "Android device",
                androidVersion = Build.VERSION.RELEASE ?: "unknown",
                sdkInt = Build.VERSION.SDK_INT,
                appVersion = BuildConfig.VERSION_NAME
            )
        }
    )

    val serverController = ApiServerController(
        gateway = gateway,
        tokenConfigured = { tokenManager.isConfigured() },
        tokenVerifier = { tokenManager.verify(it) },
        settingsProvider = { settingsStore.value },
        auditLog = auditLog
    )

    fun startServer(): Boolean {
        val ok = SunnySshService.start(appContext)
        auditUi(
            endpoint = "APP /server",
            scope = "server",
            result = if (ok) "start_requested" else "start_failed",
            status = if (ok) 200 else 500,
            detail = "Foreground API service start requested"
        )
        return ok
    }

    fun stopServer() {
        SunnySshService.stop(appContext)
        auditUi("APP /server", "server", "stop_requested", 200, "Foreground API service stop requested")
    }

    /** One-tap kill switch: revokes Sunny's token and stops the API server. */
    fun killSwitch() {
        runCatching { tokenManager.revoke() }
        runCatching { serverController.stop() }
        SunnySshService.stop(appContext)
        auditUi(
            endpoint = "APP /kill-switch",
            scope = "kill_switch",
            result = "token_revoked_server_stopped",
            status = 200,
            detail = "Kill switch engaged: Sunny token revoked and API server stopped"
        )
    }

    /** Reconciles a running service after token/port changes without starting a stopped service. */
    fun requestServerSync() {
        if (serverController.state.value.phase != ServerPhase.STOPPED) {
            SunnySshService.start(appContext)
        }
    }

    fun auditUi(endpoint: String, scope: String, result: String, status: Int = 200, detail: String = "") {
        auditLog.append(
            endpoint = endpoint,
            method = "APP",
            path = endpoint.removePrefix("APP "),
            scope = scope,
            source = "app-ui",
            remoteIp = null,
            status = status,
            result = result,
            detail = detail
        )
    }
}
