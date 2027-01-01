package com.sunnyssh.app.api

import com.sunnyssh.app.core.ConnectorCallResult
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorHttpMethod
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.SshExecResult
import kotlinx.serialization.json.JsonObject

data class SshOutcome(
    val host: HostConfig,
    val mode: String,
    val result: SshExecResult,
    val auditDetail: String
)

data class ApiCallOutcome(
    val connector: ConnectorConfig,
    val method: ConnectorHttpMethod,
    val result: ConnectorCallResult,
    val auditDetail: String
)

class GatewayException(
    val status: Int,
    val code: String,
    message: String,
    val auditDetail: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val scope: String = "gateway"
) : Exception(message)

interface Gateway {
    fun status(serverInfo: ServerInfo): JsonObject
    fun connectors(): JsonObject
    fun hosts(): JsonObject
    fun scopes(): JsonObject
    fun sshExec(hostName: String, command: String): SshOutcome
    fun apiCall(
        connectorName: String,
        method: String,
        path: String,
        body: String?,
        contentType: String? = null
    ): ApiCallOutcome
}
