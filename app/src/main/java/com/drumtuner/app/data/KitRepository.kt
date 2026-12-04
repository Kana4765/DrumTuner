package com.drumtuner.app.data

import android.content.Context
import android.util.Log

/** Local, offline storage: SharedPreferences holding kits, preferences and head measurements. */
class KitRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadKits(): List<KitProfile> {
        val json = prefs.getString(KEY_KITS, null) ?: return emptyList()
        return try {
            KitJson.decode(json)
        } catch (e: Exception) {
            Log.w(TAG, "Stored kits unreadable, starting fresh", e)
            emptyList()
        }
    }

    fun activeKitId(): String? = prefs.getString(KEY_ACTIVE, null)

    fun save(kits: List<KitProfile>, activeKitId: String) {
        prefs.edit()
            .putString(KEY_KITS, KitJson.encode(kits))
            .putString(KEY_ACTIVE, activeKitId)
            .apply()
    }

    fun loadThreshold(default: Float): Float = prefs.getFloat(KEY_THRESHOLD, default)

    fun saveThreshold(db: Float) {
        prefs.edit().putFloat(KEY_THRESHOLD, db).apply()
    }

    /** Persisted head measurements ([com.drumtuner.app.session.HeadsJson]). */
    fun loadHeadsJson(): String? = prefs.getString(KEY_HEADS, null)

    fun saveHeadsJson(json: String) {
        prefs.edit().putString(KEY_HEADS, json).apply()
    }

    fun loadTheme(): String? = prefs.getString(KEY_THEME, null)

    fun saveTheme(name: String) {
        prefs.edit().putString(KEY_THEME, name).apply()
    }

    fun loadChimesEnabled(): Boolean = prefs.getBoolean(KEY_CHIMES, true)

    fun saveChimesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHIMES, enabled).apply()
    }

    fun loadInputProfile(): String? = prefs.getString(KEY_INPUT_PROFILE, null)

    fun saveInputProfile(name: String) {
        prefs.edit().putString(KEY_INPUT_PROFILE, name).apply()
    }

    private companion object {
        const val TAG = "KitRepository"
        const val PREFS = "drumtuner"
        const val KEY_KITS = "kits_json"
        const val KEY_ACTIVE = "active_kit_id"
        const val KEY_THRESHOLD = "trigger_threshold_db"
        const val KEY_HEADS = "heads_json"
        const val KEY_THEME = "app_theme"
        const val KEY_CHIMES = "chimesEnabled"
        const val KEY_INPUT_PROFILE = "input_profile"
    }
}
