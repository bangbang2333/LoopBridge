package com.sam.closedloop.inventory

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import com.sam.closedloop.R

/** App interaction sounds, independent of system keyboard clicks; never override silent mode. */
class InventorySounds(private val context: Context) : AutoCloseable {
    // One kitten voice at a time, including rapid repeated swipes.
    private val pool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val loaded = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    private val add: Int
    private val remove: Int

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) loaded.add(id) }
        add = pool.load(context, R.raw.inventory_add, 1)
        remove = pool.load(context, R.raw.inventory_remove, 1)
    }

    fun play(delta: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val id = if (delta > 0) add else remove
        if (loaded.contains(id)) pool.play(id, .9f, .9f, 1, 0, 1f)
    }

    override fun close() { pool.release(); loaded.clear() }
}
