// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Text for the user, chosen where there is no [Context] to read it with. Two are equal when they say the same. */
data class UiText(@field:StringRes val id: Int, val args: List<Any>) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    fun text(context: Context): String = context.getString(id, *args.toTypedArray())

    @Composable
    fun text(): String = stringResource(id, *args.toTypedArray())
}
