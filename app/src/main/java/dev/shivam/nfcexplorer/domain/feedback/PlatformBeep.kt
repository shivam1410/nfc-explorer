package dev.shivam.nfcexplorer.domain.feedback

/**
 * Whether Android's own NFC discovery sound is currently audible, and whether this app can quiet it.
 *
 * The beep is played by the platform's `NfcService` on the **DTMF** stream — not the notification
 * stream, which is what this app's documentation claimed until it was measured. That single fact is
 * what makes it reachable at all: `AudioManager.setStreamVolume(STREAM_DTMF, 0, 0)` is a public API,
 * and the Tasker recipe people pass around for this is exactly that call.
 *
 * ## The catch this exists to handle
 *
 * `dumpsys audio` reports `STREAM_DTMF (aliased to: STREAM_RING)`. If muting DTMF drags the ring
 * stream down with it, silencing a tag tap would silence incoming calls — an unacceptable trade made
 * invisibly. The two streams carry separate index ranges (0..15 against ring's 0..7), which suggests
 * they move independently, but "suggests" is not good enough for someone's phone calls.
 *
 * So the coupling is **measured on the device rather than assumed**: read the ringer, mute DTMF,
 * read the ringer again, and if it moved, put it back and refuse. That is correct whichever way the
 * alias behaves, on every OEM, without this app having to know in advance.
 */
sealed interface BeepState {

    /** No audio service, or a device with a fixed volume policy. Nothing to offer the user. */
    data object Unavailable : BeepState

    /** The platform beep will sound. [level] of [max] on the DTMF stream. */
    data class Audible(val level: Int, val max: Int) : BeepState

    /**
     * DTMF is at zero, so the platform beep will not sound.
     *
     * [restoreLevel] is what it was before this app muted it, or null when the app did not do it —
     * someone who already keeps DTMF at zero gets the quiet they wanted and no undo button, because
     * this app has no idea what level to put back.
     */
    data class Silenced(val restoreLevel: Int?) : BeepState
}

/** What came of trying to quiet the platform beep. */
sealed interface BeepVerdict {

    /** DTMF is at zero and the ringer was left alone. */
    data object Silenced : BeepVerdict

    /**
     * Muting DTMF pulled the ringer down too, so it was put back.
     *
     * Reported rather than swallowed: the user asked for something this device cannot give them
     * separately, and "it didn't work" is a far better answer than a silent phone.
     */
    data object RingerCoupled : BeepVerdict

    /** The stream did not move. A fixed volume policy, or a manufacturer override. */
    data object Ineffective : BeepVerdict

    /** The platform refused the change. Muting a ring-aliased stream can require DND access. */
    data object Denied : BeepVerdict
}

object PlatformBeep {

    /**
     * Reads the outcome of a mute attempt from before-and-after volumes.
     *
     * Pure, so the one piece of judgement in this feature is tested without an `AudioManager` — the
     * adapter around it can only be verified on hardware, and hardware is where this logic would be
     * least pleasant to get wrong.
     *
     * The ringer check comes first deliberately. A device that both coupled the streams *and* landed
     * DTMF on zero has technically silenced the beep, and reporting that as success would be reading
     * the user's intent far too generously.
     */
    fun verdictOf(dtmfAfter: Int, ringBefore: Int, ringAfter: Int): BeepVerdict = when {
        ringAfter < ringBefore -> BeepVerdict.RingerCoupled
        dtmfAfter > 0 -> BeepVerdict.Ineffective
        else -> BeepVerdict.Silenced
    }
}
