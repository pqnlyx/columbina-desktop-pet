package com.columbina.pet.data

import android.content.Context
import org.json.JSONObject

data class VisibleInsets(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    companion object {
        val ZERO = VisibleInsets()
    }
}

data class ClipMeta(
    val name: String,
    val file: String,
    val frames: Int,
    val fps: Int,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val loop: Boolean,
    val visibleInsets: VisibleInsets = VisibleInsets.ZERO
)

data class SemanticPetAction(
    val id: String,
    val label: String
)

class PetAssetManifest private constructor(
    val baseWidth: Int,
    val baseHeight: Int,
    val fps: Int,
    val clips: Map<String, ClipMeta>
) {
    fun getClip(name: String): ClipMeta? = clips[name]

    companion object {
        private const val MANIFEST_ASSET_PATH = "pet/assets_manifest.json"

        val CLIP_DISPLAY_NAMES: Map<String, String> = linkedMapOf(
            "idle_float" to "待机漂浮",
            "float_sway" to "轻盈摇曳",
            "happy_tilt" to "开心歪头",
            "sing_hum" to "闭眼哼歌",
            "bow_curtsy" to "优雅行礼",
            "wave_hello" to "挥手打招呼",
            "held_dangle" to "悬空晃脚",
            "doze_nod" to "打盹点头",
            "sleep_enter" to "弯月入睡",
            "sleep_loop" to "弯月安睡",
            "sleep_wake" to "弯月唤醒",
            "spirit_enter" to "月灵互动起手",
            "spirit_exit" to "月灵互动退场",
            "run_left_enter" to "向左漫步起手",
            "run_left_exit" to "向左漫步停步",
            "run_right_enter" to "向右漫步起手",
            "run_right_exit" to "向右漫步停步"
        )

        fun displayNameFor(clipName: String): String = CLIP_DISPLAY_NAMES[clipName] ?: clipName

        val SEMANTIC_ACTIONS: List<SemanticPetAction> = listOf(
            SemanticPetAction("idle_float", "待机漂浮"),
            SemanticPetAction("float_sway", "轻盈摇曳"),
            SemanticPetAction("happy_tilt", "开心歪头"),
            SemanticPetAction("sing_hum", "闭眼哼歌"),
            SemanticPetAction("bow_curtsy", "优雅行礼"),
            SemanticPetAction("wave_hello", "挥手打招呼"),
            SemanticPetAction("spirit_interact", "与月灵互动"),
            SemanticPetAction("roam", "自由漫步"),
            SemanticPetAction("held_dangle", "悬空晃脚"),
            SemanticPetAction("doze_nod", "打盹点头"),
            SemanticPetAction("sleep_loop", "弯月安睡")
        )

        fun load(context: Context): PetAssetManifest {
            val raw = context.assets.open(MANIFEST_ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val root = JSONObject(raw)
            val baseW = root.optInt("width", 300)
            val baseH = root.optInt("height", 280)
            val fps = root.optInt("fps", 20)
            val clipsObj = root.getJSONObject("clips")
            val map = LinkedHashMap<String, ClipMeta>()
            val keys = clipsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = clipsObj.getJSONObject(key)
                val insetsObj = item.optJSONObject("visible_insets")
                val insets = if (insetsObj != null) {
                    VisibleInsets(
                        left = insetsObj.optDouble("left", 0.0).toFloat().coerceIn(0f, 0.45f),
                        top = insetsObj.optDouble("top", 0.0).toFloat().coerceIn(0f, 0.45f),
                        right = insetsObj.optDouble("right", 0.0).toFloat().coerceIn(0f, 0.45f),
                        bottom = insetsObj.optDouble("bottom", 0.0).toFloat().coerceIn(0f, 0.45f)
                    )
                } else {
                    VisibleInsets.ZERO
                }
                map[key] = ClipMeta(
                    name = key,
                    file = item.getString("file"),
                    frames = item.optInt("frames", 60),
                    fps = item.optInt("fps", fps),
                    durationMs = item.optLong("duration_ms", 3000L),
                    width = item.optInt("width", baseW),
                    height = item.optInt("height", baseH),
                    loop = item.optBoolean("loop", true),
                    visibleInsets = insets
                )
            }
            return PetAssetManifest(baseW, baseH, fps, map)
        }
    }
}
