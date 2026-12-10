package com.stride.rpg.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleSnapshotPolicyTest {
    private val battle = BattleState("one", "alice", "bob", "active", 3, mapOf("alice" to 80), emptyMap(), null)

    @Test fun ignoresResponseForPreviouslySelectedBattle() {
        assertFalse(acceptBattleSnapshot(battle.copy(id = "two"), battle))
        assertFalse(acceptBattleSnapshot(null, battle))
    }

    @Test fun oldPollCannotUndoNewerAction() {
        assertFalse(acceptBattleSnapshot(battle, battle.copy(turn = 2)))
        assertTrue(acceptBattleSnapshot(battle, battle.copy(turn = 4)))
    }

    @Test fun oldPollCannotReopenFinishedBattleOrUndoAcceptance() {
        assertFalse(acceptBattleSnapshot(battle.copy(status = "finished"), battle))
        assertFalse(acceptBattleSnapshot(battle, battle.copy(status = "pending")))
        assertTrue(acceptBattleSnapshot(battle, battle.copy(status = "finished")))
    }

    @Test fun starterDisplayNameMapsKnownAndUnknownTypes() {
        assertEquals("Moss", starterDisplayName("fox"))
        assertEquals("Bramble", starterDisplayName("bear"))
        assertEquals("Pip", starterDisplayName("wolf"))
        assertEquals("Trail pal", starterDisplayName(null))
    }
}
