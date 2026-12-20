package com.xalitoria.refer.protocol

import com.xalitoria.util.link.SignedFrames
import java.util.UUID

/**
 * What the proxy tells the server a player is on: the address the player typed to connect, such as
 * `audizian.xalitoria.com`. The server reads the referrer's name from it.
 */
class Joined(val player: UUID, val host: String) {
    init {
        require(host.length <= Protocol.MAX_HOST) { "A host name has at most ${Protocol.MAX_HOST} characters" }
    }
}

/**
 * Seals a [Joined] for the plugin channel and opens one that arrived.
 *
 * Anything a client can send to a plugin channel reaches the plugins too, and a forged message would credit a referral
 * to whoever the sender names, so each travels signed (see `SignedFrames` in link): the HMAC-SHA256 of the message and the time it was made, so that a
 * copy that is kept cannot be used later. The key is Velocity's forwarding secret, which the proxy and every server already share.
 */
object Protocol {
    const val CHANNEL = "xalirefer:main"

    /** The longest host name there is. */
    const val MAX_HOST = 255

    private val frames = SignedFrames(domain = CHANNEL, replayProtection = true)

    /** [message] signed with [secret], made at [now] (milliseconds since the epoch). */
    fun seal(secret: String, message: Joined, now: Long = System.currentTimeMillis()): ByteArray = frames.sealWith(secret, now) {
        writeLong(message.player.mostSignificantBits)
        writeLong(message.player.leastSignificantBits)
        writeUTF(message.host)
    }

    /**
     * The message in a [frame], read at [now]; null when it is unsigned, forged, signed with another secret, made by a clock that is
     * more than a minute away or cut short.
     */
    fun open(secret: String?, frame: ByteArray, now: Long = System.currentTimeMillis()): Joined? = frames.openWith(secret, frame, now) {
        try {
            Joined(UUID(readLong(), readLong()), readUTF())
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
