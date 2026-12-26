// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import java.util.Locale

/**
 * Text for the user, chosen where there is no [Context] to read it with. Two are equal when they say the same.
 * An argument can be a [UiText] too. With a [quantity], [id] is a plural.
 */
data class UiText(val id: Int, val args: List<Any>, val quantity: Int? = null) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    fun text(context: Context): String = text(context.resources)

    @Composable
    fun text(): String = text(LocalResources.current)

    /** For the logs in a report, which are always in English. */
    @SuppressLint("AppBundleLocaleChanges") // English is the default language, so every install has it.
    fun inEnglish(context: Context): String =
        text(context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }))

    private fun text(resources: Resources): String {
        val words = args.map { if (it is UiText) it.text(resources) else it }.toTypedArray()
        return if (quantity == null) resources.getString(id, *words) else resources.getQuantityString(id, quantity, *words)
    }

    companion object {
        /** The plural [id] for [quantity], which is also its first argument. */
        fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any) =
            UiText(id = id, args = listOf<Any>(quantity, *args), quantity = quantity)
    }
}
