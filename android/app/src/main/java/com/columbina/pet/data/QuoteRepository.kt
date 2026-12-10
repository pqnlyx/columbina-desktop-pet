package com.columbina.pet.data

import android.content.Context
import kotlin.random.Random

object QuoteRepository {
    private const val QUOTES_ASSET_PATH = "quotes.txt"

    private val fallbackQuotes = listOf(
        "月光落在指尖的时候，世界好像也安静下来了呢。",
        "哼着只有夜风听得见的歌，时间就会走得慢一点吧。",
        "你今天也在忙吗？偶尔也要像这样轻轻漂浮一会儿哦。",
        "闭上眼睛的话，就能听见月灵在耳边细语的声音……"
    )

    fun loadDefaultQuotes(context: Context): List<String> {
        return runCatching {
            context.assets.open(QUOTES_ASSET_PATH).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toList()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: fallbackQuotes
    }

    fun pickRandom(quotes: List<String>, lastQuote: String? = null): String {
        val pool = quotes.ifEmpty { fallbackQuotes }
        if (pool.size == 1) return pool.first()
        val candidates = if (lastQuote != null) pool.filter { it != lastQuote } else pool
        return candidates[Random.nextInt(candidates.size)]
    }
}
