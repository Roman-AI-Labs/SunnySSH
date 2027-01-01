package com.sunnyssh.app.data

import android.annotation.SuppressLint
import android.content.Context
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.DEFAULT_API_PORT
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persistent app settings. Secrets are never stored here; they live in the Keystore vault. */
// commit() is intentional: security-relevant settings and folder grants must be durable before returning.
@SuppressLint("ApplySharedPref")
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sunnyssh2_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val value: AppSettings get() = _settings.value

    private fun load(): AppSettings {
        val port = prefs.getInt(KEY_PORT, DEFAULT_API_PORT).let { if (it in 1024..65535) it else DEFAULT_API_PORT }
        val scopes = ApiScope.entries.associateWith { scope ->
            prefs.getBoolean("scope_${scope.wire}", scope.defaultEnabled)
        }
        val folders = prefs.getStringSet(KEY_GRANTED_FOLDERS, emptySet())?.sorted().orEmpty()
        return AppSettings(
            apiPort = port,
            startOnBoot = prefs.getBoolean(KEY_START_ON_BOOT, false),
            onboardingComplete = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false),
            scopes = scopes,
            grantedFolders = folders
        )
    }

    fun setApiPort(port: Int): Boolean {
        if (port !in 1024..65535) return false
        prefs.edit().putInt(KEY_PORT, port).commit()
        _settings.value = _settings.value.copy(apiPort = port)
        return true
    }

    fun setStartOnBoot(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_START_ON_BOOT, enabled).commit()
        _settings.value = _settings.value.copy(startOnBoot = enabled)
    }

    fun setOnboardingComplete(complete: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, complete).commit()
        _settings.value = _settings.value.copy(onboardingComplete = complete)
    }

    fun setScope(scope: ApiScope, enabled: Boolean) {
        prefs.edit().putBoolean("scope_${scope.wire}", enabled).commit()
        _settings.value = _settings.value.copy(scopes = _settings.value.scopes + (scope to enabled))
    }

    fun addGrantedFolder(uri: String) {
        val next = (_settings.value.grantedFolders + uri).distinct().sorted()
        prefs.edit().putStringSet(KEY_GRANTED_FOLDERS, next.toSet()).commit()
        _settings.value = _settings.value.copy(grantedFolders = next)
    }

    fun removeGrantedFolder(uri: String) {
        val next = _settings.value.grantedFolders.filterNot { it == uri }
        prefs.edit().putStringSet(KEY_GRANTED_FOLDERS, next.toSet()).commit()
        _settings.value = _settings.value.copy(grantedFolders = next)
    }

    companion object {
        private const val KEY_PORT = "api_port"
        private const val KEY_START_ON_BOOT = "start_on_boot"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_GRANTED_FOLDERS = "granted_folders"
    }
}
