// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Proxy
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

class RelayError(val status: Int) : IOException()

internal object Codec {
    init {
        System.loadLibrary("personal_reader")
    }

    external fun unpack(bytes: ByteArray, detail: Int): Array<String>
}

internal object Relay {
    private const val MAX = 13 * 1024 * 1024

    private fun <T> post(
        route: String,
        token: String,
        json: JSONObject,
        publicKey: String? = null,
        signature: String? = null,
        read: (HttpsURLConnection) -> T,
    ): T {
        val origin = BuildConfig.ORIGIN
        val c = URL("$origin/reader/v1/$route").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 10000
            c.readTimeout = if (route == "action") 85000 else 20000
            c.doOutput = true
            c.requestMethod = "POST"
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("X-Personal-Mail", "1")
            c.setRequestProperty("Origin", origin)
            c.setRequestProperty("User-Agent", "MailCraft Android")
            if (signature != null)
                c.setRequestProperty(
                    if (route == "action") "X-Action-Signature" else "X-Filing-Signature",
                    signature,
                )
            if (publicKey != null) c.setRequestProperty("X-Reader-Key", publicKey)
            if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
            val data = json.toString().toByteArray()
            c.setFixedLengthStreamingMode(data.size)
            try {
                c.outputStream.use { it.write(data) }
            } finally {
                data.fill(0)
            }
            val expected =
                if (route == "page" || route == "filing" || route == "action") 200 else 204
            if (c.responseCode != expected) throw RelayError(c.responseCode)
            return read(c)
        } finally {
            c.disconnect()
        }
    }

    fun filing(token: String, input: JSONObject, signature: String? = null) =
        response("filing", token, input, signature)

    fun mailAction(token: String, input: JSONObject, signature: String? = null) =
        response("action", token, input, signature)

    private fun response(
        route: String,
        token: String,
        input: JSONObject,
        signature: String?,
    ): JSONObject =
        post(route, token, input, signature = signature) { c ->
            c.inputStream.use { stream ->
                val bytes = stream.readNBytes(1024 * 1024 + 1)
                if (bytes.size > 1024 * 1024) throw RelayError(413)
                JSONObject(String(bytes, Charsets.UTF_8))
            }
        }

    fun login(password: String, code: String): String =
        post("login", "", JSONObject().put("password", password).put("code", code)) {
            it.field("X-Reader-Token")
        }

    fun enroll(password: String, code: String, key: PhoneKey): String =
        post("login", "", JSONObject().put("password", password).put("code", code), key.publicKey) {
            if (it.field("X-Reader-Device") != key.id) throw RelayError(502)
            it.field("X-Reader-Token")
        }

    fun challenge(id: String): String =
        post("challenge", "", JSONObject().put("id", id)) { it.field("X-Reader-Challenge") }

    fun resume(key: PhoneKey, nonce: String, proof: String, replacement: PhoneKey?): String =
        post(
            "resume",
            "",
            JSONObject()
                .put("id", key.id)
                .put("nonce", nonce)
                .put("signature", proof)
                .put("replacement", replacement?.publicKey.orEmpty()),
        ) {
            if (it.field("X-Reader-Device") != (replacement ?: key).id) throw RelayError(502)
            it.field("X-Reader-Token")
        }

    fun pause(token: String) = post("pause", token, JSONObject()) { Unit }

    fun logout(token: String) = post("logout", token, JSONObject()) { Unit }

    fun status(token: String) =
        post("status", token, JSONObject()) { it.getHeaderField("X-Reader-Snapshot") }

    fun refresh(token: String) =
        post("refresh", token, JSONObject()) { it.getHeaderField("X-Reader-Refresh") }

    private fun HttpsURLConnection.field(name: String) =
        getHeaderField(name)?.takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: throw RelayError(502)

    fun alerts(token: String) =
        post("alerts", token, JSONObject()) {
            it.field("X-Reader-Token") to it.field("X-Reader-Arrival")
        }

    fun arrival(grant: String) =
        post("arrival", grant, JSONObject()) { it.field("X-Reader-Arrival") }

    fun page(
        token: String,
        view: String,
        query: String = "",
        folder: String = "",
        id: String = "",
        snapshot: String = "",
        offset: Int = 0,
        unreadOnly: Boolean = false,
    ): Page {
        val request =
            JSONObject()
                .put("view", view)
                .put("query", query)
                .put("folder", folder)
                .put("id", id)
                .put("snapshot", snapshot)
                .put("offset", offset)
        // Preserve the original request shape for unfiltered views.
        if (unreadOnly) request.put("unreadOnly", true)
        return post("page", token, request) { c ->
            if (c.contentType != "application/json" || c.contentLengthLong > MAX)
                throw RelayError(502)
            val data = ByteArrayOutputStream()
            c.inputStream.use { source ->
                val block = ByteArray(16384)
                while (true) {
                    val n = source.read(block)
                    if (n < 0) break
                    if (data.size() + n > MAX) throw RelayError(502)
                    data.write(block, 0, n)
                }
            }
            // The JNI decoder validates the wire format and runs MailCraft MIME.
            decodePage(Codec.unpack(data.toByteArray(), if (view == "detail") 1 else 0))
        }
    }
}
