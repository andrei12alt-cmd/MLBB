package com.teahack.mlbb.remote

import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroBracketStat
import com.teahack.mlbb.models.HeroDetail
import com.teahack.mlbb.models.HeroMatchup
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Ranking(
    val slug: String, val tier: String?, val winRate: Double?, val banRate: Double?,
    val pickRate: Double?, val lowSample: Boolean
)
data class RankingSnapshot(val measuredAt: String?, val rows: List<Ranking>)
data class CounterSnapshot(val matchups: List<HeroMatchup>, val stats: List<HeroBracketStat>)

/**
 * Pure JSON parsing for the MLBBDex public API (https://mlbbdex.com/en/api-doc).
 * Unknown or missing fields stay null/empty; nothing is invented.
 */
object MlbbDexParser {
    const val IMAGE_BASE = "https://mlbbdex.com"

    fun parseHeroes(body: String): List<Hero> {
        val rows = rowsOf(body)
        val parsed = buildList {
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                val name = item.firstText("name", "hero_name", "name_hero", "heroName", "title", "localized_name")
                if (name.isBlank()) continue
                val idText = item.firstText("slug", "id", "hero_id", "id_hero", "key", "codename")
                val id = (idText.ifBlank { name }).slug()
                val roles = item.firstList("roles", "role", "hero_role", "type", "primary_role").ifEmpty { listOf("Unclassified") }
                val ratings = item.optJSONObject("ratings")
                val images = item.optJSONObject("images")
                add(Hero(
                    id = id,
                    name = name,
                    title = if (item.has("slug")) item.optString("title") else "",
                    roles = roles.joinToString(","),
                    specializations = item.firstList("specialties", "specializations", "specialty", "specialization").joinToString(","),
                    damageType = item.firstText("damageType", "damage_type", "damage").ifBlank { "Unknown" },
                    crowdControl = item.firstInt("crowd_control", "crowdControl", "cc", default = 1).coerceIn(0, 3),
                    mobility = item.firstInt("mobility", default = 1).coerceIn(0, 3),
                    durability = item.firstInt("durability", default = 1).coerceIn(0, 3),
                    sustain = item.firstInt("sustain", default = 1).coerceIn(0, 3),
                    lanes = item.firstList("lanes", "lane", "lane_roles", "recommended_lane", "positions").joinToString(","),
                    counters = item.firstList("counters", "counter", "counter_picks").joinToString(","),
                    synergies = item.firstList("synergies", "synergy", "good_with").joinToString(","),
                    portraitUrl = absolute(images?.optString("portrait")?.takeIf { it.isNotBlank() }
                        ?: item.firstText("portrait", "image", "image_url", "portrait_url").ifBlank { "/visuels/heros/$id/portrait.webp" }),
                    iconUrl = absolute(images?.optString("icon")?.takeIf { it.isNotBlank() }
                        ?: item.firstText("icon", "avatar").ifBlank { "/visuels/heros/$id/icone.webp" }),
                    offenseRating = ratings?.intOrNull("offense"),
                    durabilityRating = ratings?.intOrNull("durability"),
                    abilityEffectsRating = ratings?.intOrNull("abilityEffects"),
                    difficultyRating = ratings?.intOrNull("difficulty")
                ))
            }
        }.distinctBy { it.id }
        require(parsed.size >= 10) { "Only ${parsed.size} heroes were parsed; refusing to overwrite the local catalog." }
        return parsed
    }

    fun parseRankings(body: String): RankingSnapshot {
        val data = JSONObject(body).optJSONObject("data") ?: throw IllegalStateException("Rankings response has no data")
        val list = data.optJSONArray("heroes") ?: throw IllegalStateException("Rankings response has no heroes")
        val rows = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val slug = o.optString("slug").ifBlank { return@mapNotNull null }
            Ranking(slug, o.optString("tier").ifBlank { null }, o.doubleOrNull("winRate"), o.doubleOrNull("banRate"),
                o.doubleOrNull("pickRate"), o.optBoolean("lowSample", false))
        }
        return RankingSnapshot(data.optString("measuredAt").ifBlank { null }, rows)
    }

    /** Merges ranked statistics into heroes; heroes without a ranking keep null statistics. */
    fun applyRankings(heroes: List<Hero>, rankings: RankingSnapshot?): List<Hero> {
        if (rankings == null) return heroes
        val bySlug = rankings.rows.associateBy { it.slug }
        return heroes.map { h ->
            val r = bySlug[h.id] ?: return@map h
            h.copy(winRate = r.winRate, pickRate = r.pickRate, banRate = r.banRate, tier = r.tier, lowSample = r.lowSample)
        }
    }

    /** Parses `data` of /heroes/{slug}/counters: { bracket: { strong:[{slug,advantage}], weak:[...], winRate } }. */
    fun parseCounters(heroId: String, data: JSONObject): CounterSnapshot {
        val matchups = mutableListOf<HeroMatchup>()
        val stats = mutableListOf<HeroBracketStat>()
        for (bracket in data.keys()) {
            val b = data.optJSONObject(bracket) ?: continue
            b.doubleOrNull("winRate")?.let { stats += HeroBracketStat(heroId, bracket, it) }
            for (key in listOf("strong", "weak")) {
                val arr = b.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val opp = o.optString("slug")
                    val adv = o.doubleOrNull("advantage")
                    if (opp.isBlank() || adv == null) continue
                    if (opp != heroId) matchups += HeroMatchup(heroId, opp, bracket, adv)
                }
            }
        }
        return CounterSnapshot(matchups.distinctBy { Triple(it.heroId, it.opponentId, it.bracket) }, stats)
    }

    fun parseCountersBody(heroId: String, body: String): CounterSnapshot =
        parseCounters(heroId, JSONObject(body).optJSONObject("data") ?: throw IllegalStateException("Counters response has no data"))

    /** Parses /heroes/{slug} into cached detail. Stats are kept exactly as published. */
    fun parseDetail(heroId: String, body: String, now: Long): HeroDetail {
        val d = JSONObject(body).optJSONObject("data") ?: throw IllegalStateException("Hero profile has no data")
        val stats = d.optJSONObject("stats")
        val statLines = stats?.keys()?.asSequence()?.mapNotNull { k ->
            val v = stats.opt(k)?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            "${statLabel(k)}=$v"
        }?.joinToString("\n").orEmpty()
        val skills = d.optJSONArray("skills")
        val skillLines = (0 until (skills?.length() ?: 0)).mapNotNull { i ->
            val s = skills!!.optJSONObject(i) ?: return@mapNotNull null
            val n = s.optString("name").ifBlank { return@mapNotNull null }
            "$n\u001F${s.optString("description").replace("\n", " ")}"
        }.joinToString("\n")
        return HeroDetail(heroId, d.optString("attackType"), d.optString("resource"), d.optString("damageType"), statLines, skillLines, now)
    }

    private fun statLabel(key: String): String {
        val m = Regex("^(.*?)(\\d+)$").find(key)
        val base = (m?.groupValues?.get(1) ?: key).trimEnd('_').replace('_', ' ')
            .replace("atk", "attack").replace("def", "defense").replace("spd", "speed")
            .split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
            .replace("Hp", "HP")
        return if (m != null) "$base (Lv ${m.groupValues[2]})" else base
    }

    private fun absolute(path: String) = if (path.startsWith("http")) path else IMAGE_BASE + (if (path.startsWith("/")) path else "/$path")

    private fun rowsOf(body: String): JSONArray {
        require(body.isNotBlank()) { "Hero source returned an empty response" }
        val trimmed = body.trim()
        if (trimmed.startsWith("[")) return JSONArray(trimmed)
        val root = JSONObject(trimmed)
        return root.optJSONArray("data") ?: root.optJSONArray("heroes") ?: root.optJSONArray("results") ?: root.optJSONArray("items")
            ?: throw IllegalStateException("Unsupported hero API response: expected a data/heroes array")
    }
}

internal fun String.slug(): String = lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-')

private fun JSONObject.intOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else when (val v = opt(key)) {
    is Number -> v.toInt(); is String -> v.toIntOrNull(); else -> null
}
private fun JSONObject.doubleOrNull(key: String): Double? = if (!has(key) || isNull(key)) null else when (val v = opt(key)) {
    is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null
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
                when (val v = value.opt(index)) {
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
            val parsed = when (val value = opt(key)) { is Number -> value.toInt(); is String -> value.toIntOrNull(); else -> null }
            if (parsed != null) return parsed
        }
    }
    return default
}
