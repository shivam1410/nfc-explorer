package dev.shivam.nfcexplorer.domain.feedback

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Whether muting the DTMF stream was acceptable, decided from measurements rather than assumptions.
 *
 * `STREAM_DTMF` is reported as aliased to `STREAM_RING`, and whether that alias moves both streams
 * together could not be established off-device. This is the logic that makes the answer irrelevant:
 * the app measures the ringer either side of the change, and a phone that loses its ringer is a
 * refusal, not a success.
 */
class PlatformBeepTest {

    @Test
    fun `dtmf at zero with the ringer untouched is a success`() {
        assertEquals(
            BeepVerdict.Silenced,
            PlatformBeep.verdictOf(dtmfAfter = 0, ringBefore = 5, ringAfter = 5),
        )
    }

    @Test
    fun `a ringer that dropped is refused, even though the beep did go quiet`() {
        // The case this whole class exists for. Silencing a tag tap by silencing incoming calls is
        // not a trade to make on the user's behalf, and certainly not silently.
        assertEquals(
            BeepVerdict.RingerCoupled,
            PlatformBeep.verdictOf(dtmfAfter = 0, ringBefore = 5, ringAfter = 0),
        )
    }

    @Test
    fun `a ringer that dropped only partway is still a refusal`() {
        assertEquals(
            BeepVerdict.RingerCoupled,
            PlatformBeep.verdictOf(dtmfAfter = 0, ringBefore = 5, ringAfter = 3),
        )
    }

    @Test
    fun `a stream that would not move is reported as ineffective, not as success`() {
        // A fixed volume policy, or an OEM that pins DTMF. Saying "silenced" here would leave the
        // user hunting for a beep the app claimed it had dealt with.
        assertEquals(
            BeepVerdict.Ineffective,
            PlatformBeep.verdictOf(dtmfAfter = 11, ringBefore = 5, ringAfter = 5),
        )
    }

    @Test
    fun `a phone already on silent is not mistaken for a coupled ringer`() {
        // ringBefore is already 0, so the ringer cannot have "dropped". Without this the feature
        // would refuse to work at all for anyone who keeps their phone silent.
        assertEquals(
            BeepVerdict.Silenced,
            PlatformBeep.verdictOf(dtmfAfter = 0, ringBefore = 0, ringAfter = 0),
        )
    }

    @Test
    fun `a ringer that rose is not treated as coupling`() {
        // Something else changed it mid-flight. Not this app's problem, and not a reason to refuse.
        assertEquals(
            BeepVerdict.Silenced,
            PlatformBeep.verdictOf(dtmfAfter = 0, ringBefore = 3, ringAfter = 5),
        )
    }

    @Test
    fun `a dropped ringer outranks an ineffective mute`() {
        // The only case where the order of the two checks matters, and the one a first draft of this
        // test file missed entirely -- every other coupled case has dtmfAfter == 0, so it reaches the
        // ringer check either way and the ordering looks tested when it is not.
        //
        // RingerCoupled, not Ineffective. Both are true, but only one of them says a ringer needs
        // putting back, and that is the half the caller has to act on.
        assertEquals(
            BeepVerdict.RingerCoupled,
            PlatformBeep.verdictOf(dtmfAfter = 11, ringBefore = 5, ringAfter = 2),
        )
    }
}
