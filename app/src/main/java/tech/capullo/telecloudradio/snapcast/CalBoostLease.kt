package tech.capullo.telecloudradio.snapcast

import tech.capullo.audio.snapcast.isLocalClientId

/**
 * The text of a calibration's volume lease in the stream metadata (`calBoost`, see
 * [tech.capullo.audio.snapcast.StreamMetadata.calBoost]): one `id:percent:expiry` entry for each
 * phone whose media volume the run raises, joined by `;`. The expiry is epoch milliseconds on
 * the broadcaster's clock.
 *
 * QuantumCast holds the other copy of this format (`publishCalBoost` and `applyCalBoost` in its
 * PlaybackService): a phone of either app listens to a broadcaster of either.
 */
internal object CalBoostLease {

    /** One phone's entry: the media volume asked of it, in percent, and until when. */
    data class Entry(val percent: Int, val expiryMs: Long)

    /** The metadata value for [targets] (client id to percent); null when the run raises nobody. */
    fun format(targets: Map<String, Int>, expiryMs: Long): String? {
        if (targets.isEmpty()) return null
        return targets.entries.joinToString(";") { "${it.key}:${it.value}:$expiryMs" }
    }

    /**
     * The entry of [raw] that names this phone ([localHostId]); null when [raw] names only others.
     * The two numbers are cut from the right: a client id may hold colons (a stock snapclient's is
     * its MAC address).
     */
    fun entryFor(raw: String, localHostId: String): String? = raw.split(';').firstOrNull {
        isLocalClientId(it.substringBeforeLast(':').substringBeforeLast(':'), localHostId)
    }

    /** What [entry] asks; null when its numbers cannot be read. */
    fun read(entry: String): Entry? {
        val expiryMs = entry.substringAfterLast(':').toLongOrNull() ?: return null
        val percent = entry.substringBeforeLast(':').substringAfterLast(':').toIntOrNull()
            ?: return null
        return Entry(percent, expiryMs)
    }
}
