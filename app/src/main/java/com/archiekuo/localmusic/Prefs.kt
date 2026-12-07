package com.archiekuo.localmusic

import android.content.Context

/** v3.0 新增的設定：重開 app 還記得（播放佇列位置、音效、淡入淡出） */
object Prefs {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("v3", Context.MODE_PRIVATE)

    // ---- 音效 ----
    fun eqPreset(ctx: Context) = sp(ctx).getInt("eqPreset", 0)
    fun setEqPreset(ctx: Context, v: Int) = sp(ctx).edit().putInt("eqPreset", v).apply()
    /** 音量加大：0 / 3 / 6 / 9 dB */
    fun gainDb(ctx: Context) = sp(ctx).getInt("gainDb", 0)
    fun setGainDb(ctx: Context, v: Int) = sp(ctx).edit().putInt("gainDb", v).apply()
    fun bass(ctx: Context) = sp(ctx).getBoolean("bass", false)
    fun setBass(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("bass", v).apply()
    fun fade(ctx: Context) = sp(ctx).getBoolean("fade", false)
    fun setFade(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("fade", v).apply()

    // ---- 接著播 ----
    class Resume(val ids: List<Long>, val currentId: Long, val posMs: Long)

    fun saveResume(ctx: Context, ids: List<Long>, currentId: Long, posMs: Long) {
        sp(ctx).edit()
            .putString("resumeIds", ids.take(3000).joinToString(","))
            .putLong("resumeCur", currentId)
            .putLong("resumePos", posMs)
            .apply()
    }

    fun loadResume(ctx: Context): Resume? {
        val s = sp(ctx)
        val ids = (s.getString("resumeIds", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }
        if (ids.isEmpty()) return null
        return Resume(ids, s.getLong("resumeCur", ids[0]), s.getLong("resumePos", 0L))
    }

    fun shuffle(ctx: Context) = sp(ctx).getBoolean("shuffle", false)
    fun repeat(ctx: Context) = sp(ctx).getInt("repeat", 0)
    fun saveModes(ctx: Context, shuffle: Boolean, repeat: Int) =
        sp(ctx).edit().putBoolean("shuffle", shuffle).putInt("repeat", repeat).apply()
}

/** 音效預設組合：名稱、各頻率要加減幾 dB */
object FxPresets {
    val names = listOf("標準", "人聲清楚", "低音加強", "高音加強", "柔和", "古典", "搖滾")

    /** hz：這一段的中心頻率；回傳 dB */
    fun gainDb(preset: Int, hz: Int): Float = when (preset) {
        1 -> when { hz < 150 -> -3f; hz < 400 -> -1f; hz < 3500 -> 4f; hz < 8000 -> 2f; else -> 0f }
        2 -> when { hz < 120 -> 7f; hz < 400 -> 4f; hz < 3500 -> 0f; else -> -1f }
        3 -> when { hz < 400 -> -1f; hz < 3500 -> 1f; hz < 8000 -> 4f; else -> 6f }
        4 -> when { hz < 150 -> 2f; hz < 3500 -> 0f; hz < 8000 -> -3f; else -> -6f }
        5 -> when { hz < 150 -> 2f; hz < 3500 -> 0f; else -> 2f }
        6 -> when { hz < 150 -> 5f; hz < 400 -> 2f; hz < 3500 -> -2f; hz < 8000 -> 3f; else -> 4f }
        else -> 0f
    }
}
