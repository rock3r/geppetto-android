// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

/** A name or an address to hide, and what to write in its place. */
data class PrivateName(val value: String, val label: String)

/**
 * Takes names and addresses out of text that may leave the phone: the user's Macs and accounts by
 * name, and every IP address, local host name, email address and home folder by its shape. Labels
 * such as "Mac 1" stand in for them, so that a reader can still tell one Mac from another.
 *
 * This is the second line of defence. Code that writes a log leaves out what is private in the first place.
 */
class Scrubber(
    /** The names known now: the saved Macs and the paired helpers. */
    private val known: () -> List<PrivateName> = { emptyList() },
) {
    private val learned = LinkedHashMap<String, PrivateName>()
    private val addresses = LinkedHashMap<String, String>()
    private var compiledFor: List<PrivateName>? = null
    private var pattern: Regex? = null
    private var labels: Map<String, String> = emptyMap()

    /** Hides [value] from now on, until the app restarts: a name that is not saved anywhere. */
    @Synchronized
    fun learn(value: String, label: String) {
        if (isWorthHiding(value)) learned.putIfAbsent(value.lowercase(), PrivateName(value, label))
    }

    @Synchronized
    fun scrub(text: String): String {
        compile()
        // First: a Mac with the name "client" must not break the shape of a key.
        var result = TAILSCALE_KEY.replace(text, "[Tailscale key]")
        pattern?.let { names -> result = names.replace(result) { labels[it.value.lowercase()] ?: "[name]" } }
        result = EMAIL.replace(result, "[email]")
        result = HOME.replace(result) { "${it.groupValues[1]}[user]" }
        result = LOCAL_NAME.replace(result, "[host name]")
        result = IPV4.replace(result) { label(it.value) }
        return IPV6.replace(result) { label(it.value) }
    }

    private fun compile() {
        val names = (known() + learned.values).filter { isWorthHiding(it.value) }
        if (names == compiledFor) return
        compiledFor = names
        labels = buildMap { for (name in names) putIfAbsent(name.value.lowercase(), "[${name.label}]") }
        // The longest first: "Anna's Mac Studio" must not become "[user]'s Mac Studio".
        val choices = labels.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        pattern = if (choices.isEmpty()) null else Regex("(?<![\\p{L}\\p{N}])(?:$choices)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    }

    /** The same address gets the same label. What kind it is helps to find network problems, and names nobody. */
    private fun label(address: String): String {
        if (address == "127.0.0.1" || address == "::1" || address == "::") return address
        return addresses.getOrPut(address.lowercase()) { "[address ${addresses.size + 1}, ${addressKind(address)}]" }
    }

    private fun isWorthHiding(value: String) = value.trim().length >= 2

    private companion object {
        val TAILSCALE_KEY = Regex("tskey-[\\w-]+")
        val EMAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
        val HOME = Regex("(/(?:Users|home)/)(?!\\[)[^/\\s\"':,)]+")
        val LOCAL_NAME = Regex("(?<![\\w.-])[\\w-]+(?:\\.[\\w-]+)*\\.(?:local|lan|home|internal|ts\\.net|fritz\\.box)(?![\\w-]|\\.\\w)", RegexOption.IGNORE_CASE)
        /** Not a version of Geppetto Helper, which has four parts too. No computer has an address that starts with 0. */
        val IPV4 = Regex("(?<!version )(?!0\\.)(?<![\\d.])(?:\\d{1,3}\\.){3}\\d{1,3}(?!\\.?\\d)")

        /** Eight groups, or fewer with a "::" in place of the missing ones. A time such as 12:30:05 has neither. */
        val IPV6 = Regex(
            "(?<![\\w:.])(?:(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}|(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?)(?:%\\w+)?(?![\\w:])",
            RegexOption.IGNORE_CASE,
        )
    }
}

/** What kind of address or host name [host] is, in words that do not say which one. */
fun addressKind(host: String): String {
    val parts = host.split('.').map { it.toIntOrNull() }
    if (parts.size == 4 && parts.all { it != null && it in 0..255 }) {
        val (a, b) = parts.map { it!! }
        return when {
            a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168 -> "local network"
            a == 100 && b in 64..127 -> "Tailscale or carrier network"
            a == 169 && b == 254 -> "no network"
            else -> "internet"
        }
    }
    val lower = host.lowercase()
    return when {
        ':' in host -> if (lower.startsWith("fe80")) "IPv6, this link" else if (lower.startsWith("fd") || lower.startsWith("fc")) "IPv6, private" else "IPv6"
        lower.endsWith(".local") -> "Bonjour name"
        lower.endsWith(".ts.net") -> "Tailscale name"
        '.' in host -> "host name"
        else -> "short host name"
    }
}
