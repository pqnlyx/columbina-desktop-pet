package com.columbina.pet.widget

enum class WidgetPose {
    IDLE,
    HAPPY,
    SPIRIT,
    SHY,
    SLEEP,
    MOON_EMPTY
}

data class WidgetUiState(
    val pose: WidgetPose,
    val quote: String,
    val buttonLabel: String,
    val isFloatingOut: Boolean
)

/**
 * Pure state resolver for the Columbina Desktop Nest AppWidget (unit-testable).
 */
object WidgetStateResolver {

    val RESTING_POSES = listOf(
        WidgetPose.IDLE,
        WidgetPose.HAPPY,
        WidgetPose.SPIRIT,
        WidgetPose.SHY,
        WidgetPose.SLEEP
    )

    val SPIRIT_QUOTES = listOf(
        "哥伦比娅出去散步啦，月灵看家中~",
        "月灵轻轻晃了晃触角，正在帮你守着小窝呢。",
        "小窝里留着淡淡的月光气息，等她玩累了就会回来哦。",
        "点一下「召回小窝」，她就会立刻飞回月亮里休息啦~"
    )

    fun resolve(
        isFloatingOut: Boolean,
        hourOfDay: Int,
        batteryPercent: Int,
        poseIndex: Int,
        quotes: List<String>,
        spiritQuoteIndex: Int = 0,
        manualTap: Boolean = false
    ): WidgetUiState {
        if (isFloatingOut) {
            val safeSpiritIdx = ((spiritQuoteIndex % SPIRIT_QUOTES.size) + SPIRIT_QUOTES.size) % SPIRIT_QUOTES.size
            return WidgetUiState(
                pose = WidgetPose.MOON_EMPTY,
                quote = SPIRIT_QUOTES[safeSpiritIdx],
                buttonLabel = "召回小窝",
                isFloatingOut = true
            )
        }

        if (!manualTap && batteryPercent in 0..19) {
            return WidgetUiState(
                pose = WidgetPose.SLEEP,
                quote = "电量快见底了呢……先充会儿电，我陪你一起休息吧。",
                buttonLabel = "放出来玩",
                isFloatingOut = false
            )
        }

        if (!manualTap && (hourOfDay >= 23 || hourOfDay < 6)) {
            return WidgetUiState(
                pose = WidgetPose.SLEEP,
                quote = "夜深了哦，靠在弯月里稍微打个盹吧……",
                buttonLabel = "放出来玩",
                isFloatingOut = false
            )
        }

        val safePoseIdx = ((poseIndex % RESTING_POSES.size) + RESTING_POSES.size) % RESTING_POSES.size
        val quotePool = quotes.ifEmpty { listOf("月光落在指尖的时候，世界好像也安静下来了呢。") }
        val safeQuoteIdx = ((poseIndex % quotePool.size) + quotePool.size) % quotePool.size

        return WidgetUiState(
            pose = RESTING_POSES[safePoseIdx],
            quote = quotePool[safeQuoteIdx],
            buttonLabel = "放出来玩",
            isFloatingOut = false
        )
    }
}
