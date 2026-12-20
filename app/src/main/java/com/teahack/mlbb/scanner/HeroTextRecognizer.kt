package com.projectmei.meihub.scanner

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.projectmei.meihub.models.Hero
import kotlinx.coroutines.tasks.await

data class DetectedHero(val hero: Hero, val confidence: Float, val matchedText: String)

class HeroTextRecognizer {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    suspend fun recognize(bitmap: Bitmap, heroes: List<Hero>): List<DetectedHero> {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        val names = heroes.associateBy { it.name.lowercase() }
        return result.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val normalized = line.text.trim().lowercase()
                val match = names[normalized] ?: names.values.firstOrNull { normalized.contains(it.name.lowercase()) }
                match?.let { DetectedHero(it, if (normalized == it.name.lowercase()) .98f else .78f, line.text) }
            }
        }.distinctBy { it.hero.id }
    }
    fun close() = recognizer.close()
}
