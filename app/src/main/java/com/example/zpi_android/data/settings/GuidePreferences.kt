package com.example.zpi_android.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lokalne ustawienia podpowiedzi (tylko na tym telefonie, bez synchronizacji).
 * Na razie: czy pokazywać instrukcję montażu przed ćwiczeniem z jednym modułem.
 */
@Singleton
class GuidePreferences @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** Użytkownik zaznaczył „Nie pokazuj więcej” przy instrukcji montażu jednego modułu. */
    val isSingleModuleGuideHidden: Boolean
        get() = preferences.getBoolean(KEY_SINGLE_MODULE_GUIDE_HIDDEN, false)

    /** Instrukcja montażu jednego modułu nie pokaże się już sama (dalej jest w zakładce Czujniki). */
    fun hideSingleModuleGuide() {
        preferences.edit().putBoolean(KEY_SINGLE_MODULE_GUIDE_HIDDEN, true).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "gimu_guides"
        const val KEY_SINGLE_MODULE_GUIDE_HIDDEN = "single_module_guide_hidden"
    }
}
