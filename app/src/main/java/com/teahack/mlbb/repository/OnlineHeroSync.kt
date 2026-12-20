package com.teahack.mlbb.repository

import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroDetail
import com.teahack.mlbb.remote.CounterSnapshot
import com.teahack.mlbb.remote.MlbbDexParser
import com.teahack.mlbb.remote.RankingSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpStatusException(val code: Int, val retryAfterSeconds: Long?) : IOException("Hero source returned HTTP $code")

/**
 * Downloads the public MLBBDex catalog (community wiki data + ranked statistics).
 * Network work runs off the main thread. HTTP 429/5xx responses are retried with backoff because
 * the source rate-limits bursts of requests.
 */
class OnlineHeroSync(
    private val baseUrl: String = DEFAULT_BASE,
    private val connectTimeoutMs: Int = 12_000,
    private val readTimeoutMs: Int = 20_000,
    private val maxAttempts: Int = 4
) {
    suspend fun fetchHeroes(): List<Hero> = MlbbDexParser.parseHeroes(get("/api/v1/heroes"))
    suspend fun fetchRankings(): RankingSnapshot = MlbbDexParser.parseRankings(get("/api/v1/rankings"))
    suspend fun fetchCounters(heroId: String): CounterSnapshot = MlbbDexParser.parseCountersBody(heroId, get("/api/v1/heroes/$heroId/counters"))
    suspend fun fetchDetail(heroId: String): HeroDetail = MlbbDexParser.parseDetail(heroId, get("/api/v1/heroes/$heroId"), System.currentTimeMillis())

    suspend fun get(path: String): String {
        var attempt = 0
        while (true) {
            attempt++
            try {
                return getOnce(baseUrl + path)
            } catch (e: HttpStatusException) {
                val retryable = e.code == 429 || e.code >= 500
                if (!retryable || attempt >= maxAttempts) throw e
                delay(((e.retryAfterSeconds ?: 0L) * 1000).coerceAtLeast(1500L * attempt).coerceAtMost(15_000))
            } catch (e: IOException) {
                if (attempt >= maxAttempts) throw e
                delay(1000L * attempt)
            }
        }
    }

    private suspend fun getOnce(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "MeiHub-MLBB-Draft-Analyzer/3.0")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code, connection.getHeaderField("Retry-After")?.toLongOrNull())
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (body.isBlank()) throw IOException("Hero source returned an empty response")
            body
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        // Public MLBBDex API. No key; responses credit the Mobile Legends Wiki (CC BY-SA).
        const val DEFAULT_BASE = "https://mlbbdex.com"
        const val DEFAULT_ENDPOINT = "$DEFAULT_BASE/api/v1/heroes"
    }
}
