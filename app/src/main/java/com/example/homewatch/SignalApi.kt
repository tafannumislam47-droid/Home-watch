package com.example.homewatch

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object SignalApi {
    private const val BASE_URL = "https://pjlcpavykrkqfvvctabb.supabase.co"
    private const val PUBLISHABLE_KEY = "sb_publishable_WosbNR3OC2hRHkj55dT7HQ_gh2lfC6H"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class Session(val id: String, val token: String, val pairingCode: String? = null)

    private fun post(body: JSONObject, token: String? = null): JSONObject {
        val request = Request.Builder()
            .url("$BASE_URL/functions/v1/watch-signal")
            .header("apikey", PUBLISHABLE_KEY)
            .header("Content-Type", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .post(body.toString().toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = try { JSONObject(raw).optString("error", "Server error") }
                    catch (_: Exception) { "Server error (${response.code})" }
                throw IllegalStateException(message)
            }
            return JSONObject(raw)
        }
    }

    fun create(): Session {
        val result = post(JSONObject().put("action", "create"))
        return Session(result.getString("sessionId"), result.getString("ownerToken"),
            result.getString("pairingCode"))
    }

    fun join(code: String): Session {
        val result = post(JSONObject().put("action", "join").put("pairingCode", code))
        return Session(result.getString("sessionId"), result.getString("viewerToken"))
    }

    fun send(sessionId: String, token: String, payload: JSONObject) {
        post(JSONObject().put("action", "send").put("sessionId", sessionId)
            .put("payload", payload), token)
    }

    fun poll(sessionId: String, token: String, afterId: Long): JSONObject =
        post(JSONObject().put("action", "poll").put("sessionId", sessionId)
            .put("afterId", afterId), token)

    fun close(sessionId: String, token: String) {
        post(JSONObject().put("action", "close").put("sessionId", sessionId), token)
    }
}
