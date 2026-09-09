package dev.shivam.nfcexplorer.data.feedback

import android.content.Context
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.shivam.nfcexplorer.domain.feedback.BeepControl
import dev.shivam.nfcexplorer.domain.feedback.BeepState
import dev.shivam.nfcexplorer.domain.feedback.BeepVerdict
import dev.shivam.nfcexplorer.domain.feedback.FeedbackSettings
import dev.shivam.nfcexplorer.domain.feedback.PlatformBeep
import dev.shivam.nfcexplorer.logging.SessionLogger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Quiets Android's own NFC discovery sound by muting the DTMF stream.
 *
 * ## Why DTMF
 *
 * `NfcService` plays the discovery sound with `USAGE_ASSISTANCE_SONIFICATION`, which the framework
 * maps to `STREAM_DTMF`. This app's docs claimed the notification stream for a while, which was
 * simply wrong and made the whole thing look impossible — the beep does not follow notification
 * volume, and turning that down does nothing to it.
 *
 * ## Why it measures the ringer instead of trusting the alias
 *
 * `dumpsys audio` on Android 16 reports `STREAM_DTMF (aliased to: STREAM_RING)`. The two carry
 * separate index ranges — 0..15 against ring's 0..7 — which suggests they move independently, and
 * the Tasker recipe people use for this evidently does not cost them their ringer. But "suggests" is
 * not a basis for silencing someone's incoming calls, and the alias is exactly the sort of thing an
 * OEM reroutes.
 *
 * So the ringer is read either side of the change and put back if it moved. That is correct whether
 * the streams are coupled or not, on any device, without this class needing to know in advance —
 * which is the only honest position available when the behaviour could not be established off-device.
 *
 * Not unit-tested; [PlatformBeep] holds the judgement and is. This is the adapter.
 */
@Singleton
class AudioPlatformBeep @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: FeedbackSettings,
    private val logger: SessionLogger,
) : BeepControl {

    private val audio: AudioManager?
        get() = context.getSystemService(AudioManager::class.java)

    override fun state(): BeepState {
        val manager = audio ?: return BeepState.Unavailable
        val max = manager.getStreamMaxVolume(STREAM)
        // A device with a fixed volume policy reports no usable range; there is nothing to offer.
        if (max <= 0) return BeepState.Unavailable
        val level = manager.getStreamVolume(STREAM)
        return when (level) {
            0 -> BeepState.Silenced(restoreLevel = settings.beepRestoreLevel())
            else -> BeepState.Audible(level = level, max = max)
        }
    }

    override fun silence(): BeepVerdict {
        val manager = audio ?: return BeepVerdict.Ineffective
        val dtmfBefore = manager.getStreamVolume(STREAM)
        val ringBefore = manager.getStreamVolume(AudioManager.STREAM_RING)

        try {
            manager.setStreamVolume(STREAM, 0, 0)
        } catch (denied: SecurityException) {
            // Muting a ring-aliased stream can require Do Not Disturb access. Reported rather than
            // rethrown: the settings row turns this into a grant prompt, and a crash would be a
            // strange answer to "please make the beep quieter".
            logger.warn(
                category = CATEGORY,
                message = "the platform refused to mute the NFC beep",
                payload = mapOf("message" to (denied.message ?: "")),
            )
            return BeepVerdict.Denied
        }

        val verdict = PlatformBeep.verdictOf(
            dtmfAfter = manager.getStreamVolume(STREAM),
            ringBefore = ringBefore,
            ringAfter = manager.getStreamVolume(AudioManager.STREAM_RING),
        )

        when (verdict) {
            BeepVerdict.Silenced -> settings.setBeepRestoreLevel(dtmfBefore)

            // Both streams go back. The ringer first: if only one of the two restores succeeds, a
            // working ringer is the half that matters.
            BeepVerdict.RingerCoupled -> {
                restoreStream(AudioManager.STREAM_RING, ringBefore)
                restoreStream(STREAM, dtmfBefore)
                settings.setBeepRestoreLevel(null)
                logger.warn(
                    category = CATEGORY,
                    message = "muting the NFC beep moved the ringer on this device; undone",
                    payload = mapOf("ringBefore" to ringBefore.toString()),
                )
            }

            BeepVerdict.Ineffective, BeepVerdict.Denied -> {
                settings.setBeepRestoreLevel(null)
                logger.warn(
                    category = CATEGORY,
                    message = "the DTMF stream did not move; the NFC beep cannot be muted here",
                    payload = mapOf("level" to manager.getStreamVolume(STREAM).toString()),
                )
            }
        }
        return verdict
    }

    override fun restore() {
        val level = settings.beepRestoreLevel() ?: return
        restoreStream(STREAM, level)
        settings.setBeepRestoreLevel(null)
    }

    /**
     * Puts one stream back, reporting a refusal rather than swallowing it.
     *
     * A failure here leaves the device quieter than the user left it, which is the one outcome of
     * this feature that must never happen invisibly.
     */
    private fun restoreStream(stream: Int, level: Int) {
        runCatching { audio?.setStreamVolume(stream, level, 0) }.onFailure { failure ->
            logger.error(
                category = CATEGORY,
                message = "could not restore a stream volume",
                payload = mapOf(
                    "stream" to stream.toString(),
                    "level" to level.toString(),
                    "exception" to (failure::class.simpleName ?: "Throwable"),
                ),
            )
        }
    }

    private companion object {
        /**
         * The stream the platform's NFC sound actually plays on.
         *
         * Named rather than inlined because it is the single non-obvious fact this class depends on,
         * and the one that was wrong in the docs before it was measured.
         */
        const val STREAM = AudioManager.STREAM_DTMF
        const val CATEGORY = "feedback"
    }
}
