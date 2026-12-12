package com.kraat.lostfilmnewtv.data.network

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal class DescriptionTranslationClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun translateEnglishToRussian(text: String): String? = withContext(Dispatchers.IO) {
        val normalizedText = text.trim()
        if (baseUrl.isBlank() || normalizedText.isBlank()) {
            return@withContext null
        }

        val url = "$baseUrl/api/translate"
        val payload = json.encodeToString(
            TranslationRequestDto(
                text = normalizedText,
                sourceLanguage = "EN",
                targetLanguage = "RU",
            ),
        )
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Translation HTTP ${response.code}")
            val body = response.body?.string() ?: return@withContext null
            json.decodeFromString(TranslationResponseDto.serializer(), body)
                .text
                .trim()
                .takeIf { it.isNotBlank() }
        }
    }

    @Serializable
    private data class TranslationRequestDto(
        val text: String,
        val sourceLanguage: String,
        val targetLanguage: String,
    )

    @Serializable
    private data class TranslationResponseDto(
        val text: String,
    )

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
