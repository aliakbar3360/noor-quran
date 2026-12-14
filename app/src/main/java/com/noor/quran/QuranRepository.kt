package com.noor.quran

import android.content.Context
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.json.JSONObject
import java.io.InputStreamReader

data class QuranSurah(
    val number: Int,
    val name: String,
    val ayahs: List<QuranAyah>
)

data class QuranAyah(val number: Int, val arabic: String, val translation: String = "")

object QuranRepository {
    fun load(context: Context): List<QuranSurah> {
        val translationRoot = context.assets.open("quran_translation.json")
            .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        val translationRows = translationRoot.getJSONArray("result")
        val translations = buildMap<String, String> {
            for (index in 0 until translationRows.length()) {
                val row = translationRows.getJSONObject(index)
                val key = "${row.optString("sura")}:${row.optString("aya")}"
                put(key, row.optString("translation"))
            }
        }
        require(translations.size == 6236 && translations.values.all { it.isNotBlank() }) {
            "Persian Quran translation validation failed: expected 6236 translated ayahs"
        }

        val parser = Xml.newPullParser()
        context.assets.open("quran-uthmani.xml").use { input ->
            parser.setInput(InputStreamReader(input, Charsets.UTF_8))
            val result = mutableListOf<QuranSurah>()
            var currentNumber = 0
            var currentName = ""
            var currentAyahs = mutableListOf<QuranAyah>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "sura" -> {
                            currentNumber = parser.getAttributeValue(null, "index")?.toIntOrNull() ?: 0
                            currentName = parser.getAttributeValue(null, "name").orEmpty()
                            currentAyahs = mutableListOf()
                        }
                        "aya" -> {
                            val number = parser.getAttributeValue(null, "index")?.toIntOrNull() ?: 0
                            val text = parser.getAttributeValue(null, "text").orEmpty()
                            if (number > 0 && text.isNotBlank()) {
                                val translation = translations["$currentNumber:$number"].orEmpty()
                                currentAyahs.add(QuranAyah(number, text, translation))
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> if (parser.name == "sura" && currentNumber > 0) {
                        result.add(QuranSurah(currentNumber, currentName, currentAyahs.toList()))
                    }
                }
                event = parser.next()
            }
            require(result.size == 114) { "Quran source validation failed: expected 114 surahs, got ${result.size}" }
            require(result.sumOf { it.ayahs.size } == 6236) { "Quran source validation failed: expected 6236 ayahs" }
            require(result.all { it.ayahs.isNotEmpty() && it.ayahs.map { ayah -> ayah.number } == (1..it.ayahs.size).toList() }) {
                "Quran source validation failed: ayah sequence mismatch"
            }
            return result
        }
    }
}
