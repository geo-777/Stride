package com.stride.rpg.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stride.rpg.BuildConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.time.Instant

/** Opt-in smoke test against a disposable backend reached through adb reverse. */
@RunWith(AndroidJUnit4::class)
class UsbApiDeviceTest {
    @Test fun onboardingActivityAndBattleRoundTrip() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("strideUsbApi") == "true")
        assumeTrue(BuildConfig.API_BASE_URL == "http://127.0.0.1:18080")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val api = HttpStrideRepository(BuildConfig.API_BASE_URL, SecureTokenStore(context))
        runBlocking {
            val suffix = UUID.randomUUID().toString().replace("-", "").take(12)
            val password = UUID.randomUUID().toString()
            val one = api.authenticate("usb_a_$suffix", password, true).token
            val two = api.authenticate("usb_b_$suffix", password, true).token
            val playerOne = api.currentUser(one)
            val playerTwo = api.currentUser(two)
            assertEquals(0, playerOne.level)
            assertEquals(0, api.chooseStarter(one, "fox").level)
            api.chooseStarter(two, "bear")
            assertEquals("fox", api.publicProfile(two, playerOne.id).characterType)

            val activity = api.startActivity(one, "walking")
            api.pauseActivity(one, activity.id)
            api.resumeActivity(one, activity.id)

            // Synthetic API fixtures only. The phone never receives mock location fixes.
            val latitude = 10.52625
            val longitude = 76.2135
            val found = api.nearbySpawns(one, latitude, longitude)
                .single { it.id == "thrissur-round-snack-v1" }
            assertEquals(200, found.claimRadiusM)
            val first = ActivitySample(0, Instant.now().toString(), latitude, longitude, 5.0, speedMps = 0.0)
            api.uploadSamples(one, activity.id, listOf(first))
            delay(3_200)
            api.uploadSamples(one, activity.id, listOf(first.copy(sequence = 1, timestamp = Instant.now().toString())))
            api.claimSpawn(one, found.id, activity.id)
            assertTrue(api.nearbySpawns(one, latitude, longitude).none { it.id == found.id })
            assertTrue(api.inventory(one).any { it.item == found.item && it.quantity == 1 })
            api.feed(one, found.item, UUID.randomUUID().toString())
            assertTrue(api.currentCharacter(one).xp > 0)
            assertEquals("finished", api.finishActivity(one, activity.id).activity.status)
            assertTrue(api.activities(one).items.any { it.id == activity.id })

            api.requestFriend(one, playerTwo.id)
            api.acceptFriend(two, playerOne.id)
            val invitation = api.createBattle(one, playerTwo.id)
            val battle = api.acceptBattle(two, invitation.id)
            val next = api.battleAction(one, battle.id, "strike", UUID.randomUUID().toString())
            assertTrue(next.turn > battle.turn)
            assertEquals("complete", api.surrenderBattle(two, battle.id).status)
        }
    }
}
