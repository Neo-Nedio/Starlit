package com.hfad.starlit.data.preferences.provider

import android.content.Context

/** Limits belong to a Provider/model pair; refreshing the remote model list keeps overrides. */
object ModelTokenLimitStore {
    data class Limits(val contextWindowTokens: Int? = null, val maxOutputTokens: Int? = null)

    fun get(context: Context, providerId: Long, modelName: String): Limits {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = "$providerId:$modelName"
        return Limits(
            prefs.getInt("$key:context", 0).takeIf { it > 0 },
            prefs.getInt("$key:output", 0).takeIf { it > 0 }
        )
    }

    fun set(context: Context, providerId: Long, modelName: String, limits: Limits) {
        require(limits.contextWindowTokens == null || limits.contextWindowTokens > 0)
        require(limits.maxOutputTokens == null || limits.maxOutputTokens > 0)
        val key = "$providerId:$modelName"
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("$key:context", limits.contextWindowTokens ?: 0)
            .putInt("$key:output", limits.maxOutputTokens ?: 0)
            .apply()
    }

    private const val PREF_NAME = "model_token_limits"
}
