// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import java.text.BreakIterator

/**
 * What the phone's keyboard has typed on the Mac since the cursor was last put somewhere.
 *
 * Autocorrect replaces a word that is already typed, and the Mac takes only keys. So [change] sends
 * Backspace and the new letters. The Mac can change its text without telling the phone, which makes
 * this copy a guess. To keep a wrong guess harmless, only the last [WORDS] words can be replaced.
 */
class TypedText(private val type: (String) -> Unit, private val backspace: (Int) -> Unit) {
    private var text = ""

    /**
     * Makes the Mac's text end like [newText]. A change that starts too far back is cut: the words
     * there stay as they are, and the rest is still sent, because it can hold what the user just
     * typed. Returns false in that case: the keyboard's text is then not the Mac's any more.
     */
    fun change(newText: String): Boolean {
        val limit = lastWordsStart(text)
        val common = commonStart(text, newText)
        // Deleting from the end is the user's own Backspace: it can go as far as they like.
        if (common >= limit || common == newText.length) {
            replaceFrom(common, newText)
            return true
        }
        // Gboard keeps the number of words when it corrects several, so count from the start.
        val kept = text.substring(0, limit)
        val cut = kept + newText.substring(startOfWord(newText, words(kept)))
        replaceFrom(commonStart(text, cut), cut)
        return false
    }

    private fun replaceFrom(start: Int, newText: String) {
        val removed = characters(text.substring(start))
        if (removed > 0) backspace(removed)
        if (start < newText.length) type(newText.substring(start))
        text = newText
    }

    companion object {
        /** One press of Backspace or an arrow is one character as the user sees it, such as a whole emoji. */
        fun characters(text: String): Int {
            val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
            var count = 0
            while (breaks.next() != BreakIterator.DONE) count++
            return count
        }

        /** Where the character before [position] starts. */
        fun previousCharacter(text: String, position: Int): Int =
            BreakIterator.getCharacterInstance().apply { setText(text) }.preceding(position).coerceAtLeast(0)

        /** How many words back a correction can reach. Gboard corrects "i am" to "I am" in one step. */
        private const val WORDS = 3

        private val WORD = Regex("\\S+")

        private fun words(text: String): Int = WORD.findAll(text).count()

        private fun startOfWord(text: String, index: Int): Int =
            WORD.findAll(text).elementAtOrNull(index)?.range?.first ?: text.length

        private fun lastWordsStart(text: String): Int {
            val words = words(text)
            return if (words <= WORDS) 0 else startOfWord(text, words - WORDS)
        }

        /** How much of the two texts is the same, in whole characters. */
        private fun commonStart(one: String, other: String): Int {
            var same = one.commonPrefixWith(other).length
            while (!isBoundary(one, same) || !isBoundary(other, same)) same--
            return same
        }

        private fun isBoundary(text: String, position: Int): Boolean =
            position <= 0 || position >= text.length || BreakIterator.getCharacterInstance().apply { setText(text) }.isBoundary(position)
    }
}
