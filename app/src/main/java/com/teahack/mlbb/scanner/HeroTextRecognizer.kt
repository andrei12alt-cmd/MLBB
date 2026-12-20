package com.teahack.mlbb.scanner

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.teahack.mlbb.analysis.Side
import com.teahack.mlbb.models.Hero
import kotlinx.coroutines.tasks.await

/**
 * [side] is guessed from screen position: in the MLBB draft screen your team is listed on the left
 * half and the enemy team on the right half. [xFraction]/[yFraction] are the text centre (0..1).
 */
data class DetectedHero(
    val hero: Hero, val confidence: Float, val matchedText: String,
    val side: Side? = null, val xFraction: Float = 0f, val yFraction: Float = 0f
)

class HeroTextRecognizer {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var matcher: HeroNameMatcher? = null
    private var matcherFor: List<Hero>? = null

    suspend fun recognize(bitmap: Bitmap, heroes: List<Hero>): List<DetectedHero> {
        if (matcherFor !== heroes) { matcher = HeroNameMatcher(heroes); matcherFor = heroes }
        val m = matcher ?: return emptyList()
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        return result.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val match = m.match(line.text) ?: return@mapNotNull null
                val box = line.boundingBox
                val x = box?.let { it.exactCenterX() / w } ?: 0.5f
                val y = box?.let { it.exactCenterY() / h } ?: 0.5f
                DetectedHero(match.hero, match.confidence, line.text, if (box == null) null else if (x < 0.5f) Side.ALLY else Side.ENEMY, x, y)
            }
        }.groupBy { it.hero.id }.map { (_, list) -> list.maxBy { it.confidence } }
    }

    fun close() = recognizer.close()
}
