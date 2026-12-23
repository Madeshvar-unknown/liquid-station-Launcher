package com.liquidstation.notch

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight SharedPreferences-backed allowlist of packages allowed to show
 * notification previews in the Dynamic Notch. First launch seeds WhatsApp (if installed).
 */
object NotchPreferences {
    private const val PREFS_NAME = "notch_preferences"
    private const val KEY_ALLOWED_PACKAGES = "allowed_notch_packages"
    private val DEFAULT_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    private val _allowedPackages = MutableStateFlow<Set<String>>(emptySet())
    val allowedPackages: StateFlow<Set<String>> = _allowedPackages.asStateFlow()

    private var prefs: android.content.SharedPreferences? = null

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext
        val shared = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!shared.contains(KEY_ALLOWED_PACKAGES)) {
            val seeded = LinkedHashSet<String>()
            val pm = appContext.packageManager
            for (pkg in DEFAULT_PACKAGES) {
                val installed = try {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0) != null
                } catch (_: Exception) {
                    false
                }
                if (installed) seeded.add(pkg)
            }
            shared.edit().putStringSet(KEY_ALLOWED_PACKAGES, seeded).apply()
            _allowedPackages.value = seeded
        } else {
            _allowedPackages.value = shared.getStringSet(KEY_ALLOWED_PACKAGES, emptySet())
                ?.toSet().orEmpty()
        }
        prefs = shared
    }

    fun isAllowed(context: Context, packageName: String): Boolean {
        init(context)
        return packageName in _allowedPackages.value
    }

    fun setAllowed(context: Context, packageName: String, allowed: Boolean) {
        init(context)
        val current = _allowedPackages.value
        val updated = if (allowed) current + packageName else current - packageName
        if (updated == current) return
        _allowedPackages.value = updated
        prefs?.edit()?.putStringSet(KEY_ALLOWED_PACKAGES, updated)?.apply()
    }
}
