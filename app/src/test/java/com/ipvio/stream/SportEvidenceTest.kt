package com.ipvio.stream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportEvidenceTest {
    @Test
    fun teamOrLearnedChannelAloneNeverAutoStarts() {
        assertFalse(SportEvidence.autoEligible(4))   // "NBA: 76ers" team feed
        assertFalse(SportEvidence.autoEligible(5))   // learned for one of the teams
        assertFalse(SportEvidence.autoEligible(6))   // guesses
    }

    @Test
    fun gameSpecificEvidenceAutoStarts() {
        for (w in 0..3) assertTrue("why=$w", SportEvidence.autoEligible(w))
    }

    @Test
    fun feedNamingBothTeamsBeatsNetworkChannel() {
        // "NBA 05: 76ers vs. Rockets" before the network channel ESPN lists (the network may be on another game)
        assertTrue(SportEvidence.prio(2) < SportEvidence.prio(3))
        assertTrue(SportEvidence.prio(0) < SportEvidence.prio(2))
        assertTrue(SportEvidence.prio(1) < SportEvidence.prio(3))
        assertTrue(SportEvidence.prio(3) < SportEvidence.prio(4))
    }

    @Test
    fun nationalExclusiveMeansTeamChannelIsNotTheGame() {
        // NBA Cup semifinal on Prime Video only: the Hawks' own channel shows something else
        assertTrue(SportEvidence.nationalOnly("NBA", listOf("Prime Video")))
        assertTrue(SportEvidence.nationalOnly("NBA", listOf("NBC", "Peacock")))
        // A local channel listed too, NBA TV, no networks, or another league: no conclusion
        assertFalse(SportEvidence.nationalOnly("NBA", listOf("ESPN", "FanDuel SN Southeast")))
        assertFalse(SportEvidence.nationalOnly("NBA", listOf("NBA TV")))
        assertFalse(SportEvidence.nationalOnly("NBA", emptyList()))
        assertFalse(SportEvidence.nationalOnly("NFL", listOf("Prime Video")))
    }
}
