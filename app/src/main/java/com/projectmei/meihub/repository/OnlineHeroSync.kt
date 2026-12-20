package com.projectmei.meihub.repository

import com.projectmei.meihub.models.Hero
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Downloads a public hero catalog and normalizes common MLBB API JSON shapes.
 * Network work runs off the main thread. The result is validated before Room is replaced.
 */
class OnlineHeroSync(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val connectTimeoutMs: Int = 12_000,
    private val readTimeoutMs: Int = 20_000
) {
    suspend fun fetchHeroes(): List<Hero> = withContext(Dispatchers.IO) {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ProjectMei-MLBB-Draft-Analyzer/2.0")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "Hero source returned HTTP $code" }
            require(body.isNotBlank()) { "Hero source returned an empty response" }
            val root = JSONObjectOrArray.parse(body)
            val rows = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("data")
                    ?: root.optJSONArray("heroes")
                    ?: root.optJSONArray("results")
                    ?: root.optJSONArray("items")
                    ?: throw IllegalStateException("Unsupported hero API response: expected a data/heroes array")
                else -> throw IllegalStateException("Unsupported hero API response")
            }
            val parsed = buildList {
                for (i in 0 until rows.length()) {
                    val item = rows.optJSONObject(i) ?: continue
                    val name = item.firstText("name", "hero_name", "name_hero", "heroName", "title", "localized_name")
                    if (name.isBlank()) continue
                    val idText = item.firstText("id", "hero_id", "id_hero", "key", "slug", "codename")
                    val id = (idText.ifBlank { name }).slug()
                    val roles = item.firstList("roles", "role", "hero_role", "type", "primary_role").ifEmpty { listOf("Unclassified") }
                    val specs = item.firstList("specializations", "specialty", "specialties", "specialization").joinToString(",")
                    val lanes = item.firstList("lanes", "lane", "lane_roles", "recommended_lane", "positions").joinToString(",")
                    val damage = item.firstText("damage_type", "damageType", "damage").ifBlank { "Unknown" }
                    val portrait = item.firstText("portrait", "image", "image_url", "icon", "cover", "avatar", "hero_image", "portrait_url", "artwork").ifBlank { "https://mlbbdex.com/visuels/heros/$id/portrait.webp" }
                    add(Hero(
                        id = id,
                        name = name,
                        roles = roles.joinToString(","),
                        specializations = specs,
                        damageType = damage,
                        crowdControl = item.firstInt("crowd_control", "crowdControl", "cc", default = 1).coerceIn(0, 3),
                        mobility = item.firstInt("mobility", default = 1).coerceIn(0, 3),
                        durability = item.firstInt("durability", default = 1).coerceIn(0, 3),
                        sustain = item.firstInt("sustain", default = 1).coerceIn(0, 3),
                        lanes = lanes,
                        counters = item.firstList("counters", "counter", "counter_picks").joinToString(","),
                        synergies = item.firstList("synergies", "synergy", "good_with").joinToString(","),
                        portraitUrl = portrait
                    ))
                }
            }.distinctBy { it.id }
            require(parsed.size >= 10) { "Only ${parsed.size} heroes were parsed; refusing to overwrite the local catalog." }
            parsed
        } finally {
            connection.disconnect()
        }
    }

    private fun String.slug(): String = lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-").trim('-')

    companion object {
        // Public MLBBDex endpoint. The service documents a weekly community-wiki data sync and CC BY-SA source credit.
        const val DEFAULT_ENDPOINT = "https://mlbbdex.com/api/v1/heroes"
    }
}

private object JSONObjectOrArray {
    fun parse(raw: String): Any {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
    }
}

private fun JSONObject.firstText(vararg keys: String): String {
    for (key in keys) {
        val value = opt(key) ?: continue
        if (value == JSONObject.NULL) continue
        when (value) {
            is String, is Number -> value.toString().takeIf { it.isNotBlank() }?.let { return it }
            is JSONObject -> value.optString("name").takeIf { it.isNotBlank() }?.let { return it }
        }
    }
    return ""
}

private fun JSONObject.firstList(vararg keys: String): List<String> {
    for (key in keys) {
        val value = opt(key) ?: continue
        val values = when (value) {
            is JSONArray -> (0 until value.length()).mapNotNull { index ->
                val v = value.opt(index)
                when (v) {
                    is JSONObject -> v.optString("name").takeIf { it.isNotBlank() }
                    is String -> v.takeIf { it.isNotBlank() }
                    else -> null
                }
            }
            is String -> value.split(",", "/", "|").map { it.trim() }.filter { it.isNotBlank() }
            else -> emptyList()
        }
        if (values.isNotEmpty()) return values
    }
    return emptyList()
}

private fun JSONObject.firstInt(vararg keys: String, default: Int): Int {
    for (key in keys) {
        if (has(key)) {
            val value = opt(key)
            val parsed = when (value) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
    }
    return default
}
