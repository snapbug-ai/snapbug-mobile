package io.snapbug.sdk.network.core

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Header names whose values never leave the device by default. Matched case-insensitively. */
internal val DEFAULT_REDACTED_HEADERS: Set<String> = setOf(
    "Authorization",
    "Proxy-Authorization",
    "Cookie",
    "Set-Cookie",
    "X-Api-Key",
    "X-Auth-Token",
    "X-Access-Token",
    "X-Refresh-Token",
)

/**
 * JSON fields, form fields and URL query parameters whose values never leave the device by default.
 * Matched ignoring case, `_` and `-`, so `accessToken` also covers `access_token` and `Access-Token`.
 */
internal val DEFAULT_REDACTED_FIELDS: Set<String> = setOf(
    "password", "passwd", "passphrase", "secret", "clientSecret",
    "token", "accessToken", "refreshToken", "idToken", "sessionToken", "authToken",
    "apiKey", "privateKey", "mnemonic", "seedPhrase",
    "authorization", "otp", "cvv", "cvc",
)

/**
 * Masks secrets in network messages right before they leave the device.
 *
 * It works on the wire JSON (`requestHeaders`, `responseHeaders`, `url`, `requestBody`,
 * `responseBody`, WebSocket `message`), so every source is covered by the same rules: the OkHttp,
 * Ktor, Apollo and gRPC integrations and the messages the iOS, Flutter and React Native layers
 * forward through [io.snapbug.sdk.Snapbug.sendPluginMessage].
 *
 * Only primitive values are masked: a `token` field holding an object (a crypto token, say) stays
 * readable.
 */
internal class NetworkRedactor(
    headers: Set<String> = DEFAULT_REDACTED_HEADERS,
    fields: Set<String> = DEFAULT_REDACTED_FIELDS,
) {
    private val headers = headers.mapTo(HashSet()) { it.lowercase() }
    private val fields = fields.mapTo(HashSet()) { it.normalized() }

    val isEmpty: Boolean get() = headers.isEmpty() && fields.isEmpty()

    fun redactMessage(json: String): String {
        if (isEmpty) return json
        val root = runCatching { SnapbugEncoder.json.parseToJsonElement(json) }.getOrNull() as? JsonObject
            ?: return json
        val redacted = JsonObject(
            root.mapValues { (key, value) ->
                when (key) {
                    "requestHeaders", "responseHeaders" -> redactHeaders(value)
                    "url" -> value.mapString(::redactUrl)
                    "requestBody", "responseBody", "message" -> value.mapString(::redactBody)
                    else -> value
                }
            },
        )
        return if (redacted == root) json else SnapbugEncoder.json.encodeToString(JsonElement.serializer(), redacted)
    }

    private fun redactHeaders(value: JsonElement): JsonElement {
        val obj = value as? JsonObject ?: return value
        return JsonObject(
            obj.mapValues { (name, v) -> if (name.lowercase() in headers && v !is JsonNull) MASKED else v },
        )
    }

    fun redactUrl(url: String): String {
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return url
        val fragmentStart = url.indexOf('#', queryStart).let { if (it < 0) url.length else it }
        val query = url.substring(queryStart + 1, fragmentStart)
        return url.substring(0, queryStart + 1) + redactForm(query) + url.substring(fragmentStart)
    }

    fun redactBody(body: String): String {
        val trimmed = body.trimStart()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val parsed = runCatching { SnapbugEncoder.json.parseToJsonElement(body) }.getOrNull() ?: return body
            val redacted = redactJson(parsed)
            return if (redacted == parsed) body else SnapbugEncoder.json.encodeToString(JsonElement.serializer(), redacted)
        }
        return if (looksLikeForm(body)) redactForm(body) else body
    }

    private fun redactJson(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (key, value) ->
                if (value is JsonPrimitive && value !is JsonNull && key.normalized() in fields) MASKED else redactJson(value)
            },
        )
        is JsonArray -> JsonArray(element.map(::redactJson))
        else -> element
    }

    private fun redactForm(form: String): String = form.split('&').joinToString("&") { pair ->
        val eq = pair.indexOf('=')
        if (eq > 0 && pair.substring(0, eq).normalized() in fields) pair.substring(0, eq + 1) + MASK else pair
    }

    private fun looksLikeForm(body: String): Boolean =
        body.isNotEmpty() && '=' in body && body.none { it.isWhitespace() }

    private fun JsonElement.mapString(transform: (String) -> String): JsonElement {
        val primitive = this as? JsonPrimitive ?: return this
        if (!primitive.isString) return this
        val original = primitive.content
        val changed = transform(original)
        return if (changed == original) this else JsonPrimitive(changed)
    }

    private fun String.normalized(): String = lowercase().filter { it != '_' && it != '-' }

    companion object {
        const val MASK = "******"
        private val MASKED = JsonPrimitive(MASK)
    }
}
