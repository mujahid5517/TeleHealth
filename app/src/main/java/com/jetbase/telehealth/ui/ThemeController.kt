package com.jetbase.telehealth.ui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists the user's light/dark preference without coupling the UI to Android settings. */
object ThemeController {
    private const val PREFS = "telehealth_theme"
    private const val KEY_DARK = "dark"
    private val _darkTheme = MutableStateFlow(false)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _darkTheme.value = prefs.getBoolean(KEY_DARK, false)
    }

    fun setDarkTheme(enabled: Boolean, context: Context) {
        _darkTheme.value = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DARK, enabled).apply()
    }
}
