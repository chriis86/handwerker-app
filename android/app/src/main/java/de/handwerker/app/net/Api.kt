package de.handwerker.app.net

import de.handwerker.app.data.Prefs
import de.handwerker.app.data.UserInfo
import de.handwerker.app.data.json
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String, val code: Int = 0) : Exception(message)

/** Verbindung zum Handwerker-Server */
class Api(private val prefs: Prefs) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun req(path: String, auth: Boolean = true): Request.Builder {
        val b = Request.Builder().url(prefs.serverUrl + path)
        if (auth) b.header("Authorization", "Bearer ${prefs.token}")
        return b
    }

    private fun exec(r: Request): String {
        val resp: Response = try {
            client.newCall(r).execute()
        } catch (e: IOException) {
            throw ApiException("Server nicht erreichbar (${prefs.serverUrl})")
        }
        resp.use {
            val body = it.body?.string() ?: ""
            if (!it.isSuccessful) {
                val msg = runCatching {
                    val d = json.parseToJsonElement(body).jsonObject["detail"]
                    (d as? JsonPrimitive)?.contentOrNull
                }.getOrNull() ?: when (it.code) {
                    401 -> "Anmeldung abgelaufen – bitte neu anmelden"
                    422 -> "Eingabe ungültig"
                    else -> "Serverfehler ${it.code}"
                }
                throw ApiException(msg, it.code)
            }
            return body
        }
    }

    fun health(): Boolean = runCatching {
        exec(req("/api/health", auth = false).get().build()).contains("\"ok\"")
    }.getOrDefault(false)

    data class LoginResult(val token: String, val user: UserInfo)

    fun login(username: String, password: String): LoginResult {
        val body = buildJsonObject { put("username", username); put("password", password) }
        val res = json.parseToJsonElement(
            exec(req("/api/login", auth = false).post(body.toString().toRequestBody(jsonType)).build())
        ).jsonObject
        return LoginResult(
            res["token"]!!.jsonPrimitive.content,
            json.decodeFromJsonElement(UserInfo.serializer(), res["user"]!!),
        )
    }

    fun logout() = runCatching { exec(req("/api/logout").post("{}".toRequestBody(jsonType)).build()) }

    fun sync(body: JsonObject): JsonObject =
        json.parseToJsonElement(exec(req("/api/sync").post(body.toString().toRequestBody(jsonType)).build())).jsonObject

    fun users(): List<UserInfo> =
        json.decodeFromString(ListSerializer(UserInfo.serializer()), exec(req("/api/users").get().build()))

    fun createUser(username: String, displayName: String, password: String): UserInfo {
        val body = buildJsonObject {
            put("username", username); put("displayName", displayName); put("password", password)
        }
        return json.decodeFromString(
            UserInfo.serializer(),
            exec(req("/api/users").post(body.toString().toRequestBody(jsonType)).build()),
        )
    }

    fun patchUser(id: String, body: JsonObject): UserInfo = json.decodeFromString(
        UserInfo.serializer(),
        exec(req("/api/users/$id").patch(body.toString().toRequestBody(jsonType)).build()),
    )

    fun upload(id: String, file: File) {
        exec(req("/api/files/$id").put(file.asRequestBody("image/jpeg".toMediaType())).build())
    }

    /** true = geladen, false = gibt es (noch) nicht auf dem Server */
    fun download(id: String, target: File): Boolean {
        val resp = try {
            client.newCall(req("/api/files/$id").get().build()).execute()
        } catch (e: IOException) {
            throw ApiException("Server nicht erreichbar")
        }
        resp.use {
            if (it.code == 404) return false
            if (!it.isSuccessful) throw ApiException("Foto-Download fehlgeschlagen (${it.code})")
            val tmp = File(target.parentFile, target.name + ".tmp")
            it.body!!.byteStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
            tmp.renameTo(target)
            return true
        }
    }
}
