package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.AiRecovery
import com.justcolaboy.boardnote.data.classifyAiFailure
import org.junit.Assert.assertEquals
import org.junit.Test

class AiRecoveryTest {
    @Test fun distinguishesGatewayFailures() {
        val cases = listOf(
            Triple(429, "trial_quota", AiRecovery.TeamQuota),
            Triple(429, "rate", AiRecovery.Rate),
            Triple(428, "invite", AiRecovery.Invite),
            Triple(401, "token", AiRecovery.Reauthenticate),
            Triple(410, "trial_closed", AiRecovery.Closed),
            Triple(504, null, AiRecovery.Timeout),
            Triple(503, null, AiRecovery.Unavailable)
        )
        cases.forEach { (status, code, expected) ->
            assertEquals(expected, classifyAiFailure(status, code, true).recovery)
        }
        assertEquals(AiRecovery.Settings, classifyAiFailure(401, null, false).recovery)
    }
}
