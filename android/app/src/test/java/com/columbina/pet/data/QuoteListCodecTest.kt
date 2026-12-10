package com.columbina.pet.data

import org.junit.Assert.assertEquals
import org.junit.Test

class QuoteListCodecTest {

    private val defaults = listOf("默认台词一", "默认台词二")

    @Test
    fun decode_fallsBackToDefaultsWhenNullOrBlank() {
        assertEquals(defaults, QuoteListCodec.decode(null, defaults))
        assertEquals(defaults, QuoteListCodec.decode("   \n  ", defaults))
    }

    @Test
    fun addUpdateDelete_persistsAndProtectsLastQuote() {
        val added = QuoteListCodec.add(defaults, "  新月光台词  ")
        assertEquals(listOf("默认台词一", "默认台词二", "新月光台词"), added)

        val encoded = QuoteListCodec.encode(added)
        val decoded = QuoteListCodec.decode(encoded, defaults)
        assertEquals(added, decoded)

        val updated = QuoteListCodec.update(decoded, 1, "修改后的台词")
        assertEquals(listOf("默认台词一", "修改后的台词", "新月光台词"), updated)

        val afterDelete1 = QuoteListCodec.delete(updated, 0)
        val afterDelete2 = QuoteListCodec.delete(afterDelete1, 0)
        assertEquals(listOf("新月光台词"), afterDelete2)

        // Must NOT delete the last remaining quote
        val protected = QuoteListCodec.delete(afterDelete2, 0)
        assertEquals(listOf("新月光台词"), protected)
    }
}
