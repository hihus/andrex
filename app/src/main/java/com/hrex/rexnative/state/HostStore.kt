package com.hrex.rexnative.state

import android.content.Context
import com.hrex.rexnative.model.Host
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class HostStore(context: Context) {
    private val prefs = context.getSharedPreferences("rex.native.v1", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadHosts(): List<Host> {
        val raw = prefs.getString(KEY_HOSTS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<Host>>(raw)
        }.getOrDefault(emptyList())
    }

    fun saveHosts(hosts: List<Host>) {
        prefs.edit().putString(KEY_HOSTS, json.encodeToString(hosts)).apply()
    }

    var lastHostId: String?
        get() = prefs.getString(KEY_LAST_HOST, null)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_LAST_HOST) else putString(KEY_LAST_HOST, value)
            }.apply()
        }

    var ownBlockMode: String
        get() = prefs.getString(KEY_OWN_MODE, "take") ?: "take"
        set(value) {
            prefs.edit().putString(KEY_OWN_MODE, value).apply()
        }

    var language: String
        get() = prefs.getString(KEY_LANGUAGE, com.hrex.rexnative.LocaleHelper.SYSTEM)
            ?: com.hrex.rexnative.LocaleHelper.SYSTEM
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value).apply()
        }

    var orientation: String
        get() = prefs.getString(KEY_ORIENTATION, com.hrex.rexnative.OrientationHelper.PORTRAIT)
            ?: com.hrex.rexnative.OrientationHelper.PORTRAIT
        set(value) {
            prefs.edit().putString(KEY_ORIENTATION, value).apply()
        }

    var quickKeyOrder: String
        get() = prefs.getString(KEY_QUICK_KEYS, null)
            ?: com.hrex.rexnative.model.QuickKey.defaultOrder.joinToString(",")
        set(value) {
            prefs.edit().putString(KEY_QUICK_KEYS, value).apply()
        }

    fun knownHostKey(endpoint: String): String? =
        prefs.getString("hostkey.$endpoint", null)

    fun saveKnownHostKey(endpoint: String, fingerprint: String) {
        prefs.edit().putString("hostkey.$endpoint", fingerprint).apply()
    }

    companion object {
        private const val KEY_HOSTS = "hosts.v1"
        private const val KEY_LAST_HOST = "lastHost.v1"
        private const val KEY_OWN_MODE = "ownBlockMode.v1"
        private const val KEY_LANGUAGE = "language.v1"
        private const val KEY_ORIENTATION = "orientation.v1"
        private const val KEY_QUICK_KEYS = "quickKeys.v1"
    }
}
