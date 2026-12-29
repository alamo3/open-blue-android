package io.github.alamo3.openblue.api

/** A climate preset as listed in the app and the widget: one from Bluelink, or one saved on this phone. */
data class ListedPreset(
    /** What the saved order knows it by. */
    val key: String,
    val settings: ClimateSettings,
    val fromServer: Boolean,
    val isDefault: Boolean,
)

/**
 * The user's order for climate presets, kept on this phone as a list of keys. Bluelink's presets
 * and the phone's own share one order; presets it doesn't know yet go at the end.
 */
object PresetOrder {
    private fun key(p: ServerPreset) = "bluelink:${p.id ?: p.settings.name}"
    private fun key(p: ClimateSettings) = "phone:${p.name}"

    fun arrange(server: List<ServerPreset>, local: List<ClimateSettings>, order: List<String>): List<ListedPreset> {
        val all = server.map { ListedPreset(key(it), it.settings, fromServer = true, isDefault = it.isDefault) } +
            local.map { ListedPreset(key(it), it, fromServer = false, isDefault = false) }
        return all.sortedBy { p -> order.indexOf(p.key).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /**
     * The order after moving [key] one place along [shown] (as [arrange] returned it), earlier or
     * later. Keys that aren't on screen (Bluelink's presets before they load) keep their places.
     */
    fun moved(shown: List<ListedPreset>, order: List<String>, key: String, later: Boolean): List<String> {
        val from = shown.indexOfFirst { it.key == key }
        val neighbour = shown.getOrNull(from + if (later) 1 else -1)?.key
        if (from < 0 || neighbour == null) return order
        val full = (order + shown.map { it.key }).distinct().toMutableList()
        val a = full.indexOf(key)
        val b = full.indexOf(neighbour)
        full[a] = neighbour
        full[b] = key
        return full
    }
}
