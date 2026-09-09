package dev.shivam.nfcexplorer.domain.feedback

/**
 * Reads and quiets Android's own NFC discovery sound.
 *
 * A seam for the usual reason: on the far side of it is `AudioManager`, which does not exist on the
 * JVM. The one piece of judgement — whether a mute attempt was acceptable — is [PlatformBeep], and
 * that is tested without a device.
 */
interface BeepControl {

    /** What the platform beep is doing right now. Cheap; safe to call on every resume. */
    fun state(): BeepState

    /**
     * Mutes the DTMF stream, recording the previous level so it can be put back.
     *
     * Undoes itself and returns [BeepVerdict.RingerCoupled] if the ringer moved as a side effect.
     * Never throws.
     */
    fun silence(): BeepVerdict

    /** Puts DTMF back to the level recorded when it was silenced. A no-op if there is none. */
    fun restore()
}
