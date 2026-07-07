package ch.kidsaquarium.scanner.data

import android.content.Context

/** Persists the paired aquarium server base URL in SharedPreferences. */
class ServerPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("kids_aquarium", Context.MODE_PRIVATE)

    var serverUrl: String?
        get() = prefs.getString(KEY_URL, null)
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_URL) else putString(KEY_URL, value.trimEnd('/'))
            }.apply()
        }

    private companion object {
        const val KEY_URL = "server_url"
    }
}
