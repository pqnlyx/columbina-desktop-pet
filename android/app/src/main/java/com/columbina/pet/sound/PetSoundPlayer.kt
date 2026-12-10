package com.columbina.pet.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.columbina.pet.R

class PetSoundPlayer(context: Context) {
    private val soundPool: SoundPool
    private var clickSoundId: Int = 0
    private var loaded: Boolean = false

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var volume: Float = 0.55f

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(attrs)
            .build()
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0 && sampleId == clickSoundId) {
                loaded = true
            }
        }
        clickSoundId = soundPool.load(context, R.raw.click, 1)
    }

    fun playClick() {
        if (!enabled || !loaded || clickSoundId == 0) return
        val v = volume.coerceIn(0f, 1f)
        if (v <= 0.01f) return
        soundPool.play(clickSoundId, v, v, 1, 0, 1.0f)
    }

    fun release() {
        soundPool.release()
    }
}
