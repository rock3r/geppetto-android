// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import androidx.annotation.StringRes
import dev.sebastiano.geppetto.app.R

/** What a Mac looks like, for its icon. */
enum class MacKind(/** For people who do not see the icon. */ @field:StringRes val words: Int) {
    Laptop(R.string.kind_laptop), IMac(R.string.kind_imac), Mini(R.string.kind_mini), Studio(R.string.kind_studio), Pro(R.string.kind_pro);

    companion object {
        /** The kind of a [model] such as "MacBookPro18,2" or "Mac13,1"; `null` for one that is not known. */
        fun of(model: String?): MacKind? {
            val name = model?.trim() ?: return null
            val number = name.removePrefix("Mac")
            return when {
                name.startsWith("MacBook") -> Laptop
                name.startsWith("iMac") -> IMac
                name.startsWith("Macmini") -> Mini
                name.startsWith("MacPro") -> Pro
                number in LAPTOPS -> Laptop
                number in IMACS -> IMac
                number in MINIS -> Mini
                number in STUDIOS -> Studio
                number in PROS -> Pro
                else -> null
            }
        }

        // Since 2022 the name of a model no longer says what it is. These are from the list of device
        // types in macOS 27.3 (CoreTypes.bundle), which also has the models of 2026.
        private val LAPTOPS = setOf(
        "14,2", "14,5", "14,6", "14,7", "14,9", "14,10", "14,15", "15,3", "15,6", "15,7", "15,8", "15,9", "15,10", "15,11", "15,12", "15,13", "16,1",
        "16,5", "16,6", "16,7", "16,8", "16,12", "16,13", "17,2", "17,3", "17,4", "17,5", "17,6", "17,7", "17,8", "17,9", "17,10", "17,11", "17,12",
        "17,13", "18,1",
        )
        private val IMACS = setOf("15,4", "15,5", "16,2", "16,3", "18,2", "18,3", "18,4")
        private val MINIS = setOf("14,3", "14,12", "16,10", "16,11", "17,16", "18,5")
        private val STUDIOS = setOf("13,1", "13,2", "14,13", "14,14", "15,14", "16,9", "17,14", "17,15")
        private val PROS = setOf("14,8")
    }
}

/** Whether [model] is a Mac with an Intel processor, which has no High Performance mode. An unknown model is not. */
fun isIntelMac(model: String?): Boolean {
    val name = model?.trim() ?: return false
    return INTEL_ERA_NAMES.any(name::startsWith) && name !in OLD_NAMES_WITH_APPLE_SILICON
}

// Since 2022 every new Mac is a "Mac14,2" and the like. Only these older names can have an Intel processor.
private val INTEL_ERA_NAMES = listOf("MacBook", "iMac", "Macmini", "MacPro")
private val OLD_NAMES_WITH_APPLE_SILICON = setOf(
    "MacBookAir10,1", "MacBookPro17,1", "MacBookPro18,1", "MacBookPro18,2", "MacBookPro18,3", "MacBookPro18,4", "Macmini9,1", "iMac21,1", "iMac21,2",
)
