package com.sunnyssh.app.integration

import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorTemplate

/** Built-in connector definitions. They are editable templates, not hard-coded integrations. */
object ConnectorTemplates {
    val all: List<ConnectorTemplate> = listOf(
        ConnectorTemplate(
            id = "generic",
            name = "Generic HTTP API",
            description = "Any REST API. You choose the base URL, auth type and credential from the vault.",
            defaultBaseUrl = "",
            authType = AuthType.BEARER
        ),
        ConnectorTemplate(
            id = "home_assistant",
            name = "Home Assistant",
            description = "Home Assistant REST API using a long-lived access token.",
            defaultBaseUrl = "http://homeassistant.local:8123/api",
            authType = AuthType.BEARER
        ),
        ConnectorTemplate(
            id = "github",
            name = "GitHub",
            description = "GitHub REST API using a fine-grained personal access token.",
            defaultBaseUrl = "https://api.github.com",
            authType = AuthType.BEARER
        ),
        ConnectorTemplate(
            id = "octoprint",
            name = "OctoPrint",
            description = "OctoPrint REST API using an application API key in X-Api-Key.",
            defaultBaseUrl = "http://octopi.local/api",
            authType = AuthType.HEADER,
            defaultHeaderName = "X-Api-Key"
        ),
        ConnectorTemplate(
            id = "radarr",
            name = "Radarr",
            description = "Radarr v3 API using an API key in X-Api-Key.",
            defaultBaseUrl = "http://localhost:7878/api/v3",
            authType = AuthType.HEADER,
            defaultHeaderName = "X-Api-Key"
        ),
        ConnectorTemplate(
            id = "sonarr",
            name = "Sonarr",
            description = "Sonarr v3 API using an API key in X-Api-Key.",
            defaultBaseUrl = "http://localhost:8989/api/v3",
            authType = AuthType.HEADER,
            defaultHeaderName = "X-Api-Key"
        ),
        ConnectorTemplate(
            id = "ntfy",
            name = "ntfy",
            description = "ntfy push notifications using a Bearer access token.",
            defaultBaseUrl = "https://ntfy.sh",
            authType = AuthType.BEARER
        )
    )

    fun byId(id: String): ConnectorTemplate = all.firstOrNull { it.id == id } ?: all.first()
}
