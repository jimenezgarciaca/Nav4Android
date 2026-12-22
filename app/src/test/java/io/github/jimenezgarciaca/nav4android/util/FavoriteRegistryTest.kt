package io.github.jimenezgarciaca.nav4android.util

import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FavoriteRegistryTest {

    @Before
    fun reset() {
        FavoriteRegistry.onChange = null
        FavoriteRegistry.clear()
    }

    @After
    fun dropTheListener() {
        FavoriteRegistry.onChange = null
    }

    @Test
    fun untouchedItemFollowsTheServer() {
        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun starringWinsOverAServerThatDoesNotSayStarred() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun unstarringWinsOverAServerStillSayingStarred() {
        FavoriteRegistry.set(Kind.ALBUM, "1", false)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun onlyTheItemThatWasTouchedIsAffected() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "2", false))
    }

    @Test
    fun theSameIdUnderADifferentKindIsADifferentItem() {
        FavoriteRegistry.set(Kind.SONG, "1234", true)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1234", false))
        assertFalse(FavoriteRegistry.resolve(Kind.ARTIST, "1234", false))
        assertTrue(FavoriteRegistry.resolve(Kind.SONG, "1234", false))
    }

    @Test
    fun aNullIdFallsBackToTheServer() {
        FavoriteRegistry.set(Kind.SONG, null, true)

        assertFalse(FavoriteRegistry.resolve(Kind.SONG, null, false))
        assertTrue(FavoriteRegistry.resolve(Kind.SONG, null, true))
    }

    @Test
    fun aRefusedChangeLeavesTheEarlierDecisionStanding() {
        FavoriteRegistry.set(Kind.ALBUM, "1", false)
        var record = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(record)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun aRefusedFirstChangeFallsBackToTheServer() {
        var record = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(record)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun aLateRefusalLeavesALaterDecisionAlone() {
        var record = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(record)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun twoRefusalsFallBackToTheServerInEitherOrder() {
        var first = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var second = FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.strike(first)
        FavoriteRegistry.strike(second)
        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))

        FavoriteRegistry.clear()
        first = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        second = FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.strike(second)
        FavoriteRegistry.strike(first)
        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRefusedRetryVoidsTheQueuedDecisionToo() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var retry = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(retry)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRefusedRetryStopsAtAnAcceptedDecisionBeneathIt() {
        FavoriteRegistry.accept(FavoriteRegistry.set(Kind.ALBUM, "1", true))
        var retry = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(retry)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRefusedRetryStopsAtTheOtherDecisionBeneathIt() {
        FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var retry = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(retry)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun aRefusalDoesNotReachAnAcceptedDecisionAboveIt() {
        var first = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.accept(FavoriteRegistry.set(Kind.ALBUM, "1", true))
        FavoriteRegistry.strike(first)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun anAcceptedDecisionCannotBeStruck() {
        var record = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.accept(record)
        FavoriteRegistry.strike(record)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aLateAcceptanceRevivesAStruckRecord() {
        var record = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(record)
        FavoriteRegistry.accept(record)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRecordBuriedByACascadeRevivesWhenItsOwnRequestIsAccepted() {
        var first = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var second = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(second)
        FavoriteRegistry.accept(first)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRefusalSkipsAStruckRecordOfTheOtherDecision() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var unstar = FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.strike(unstar)
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(star)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aRecordIsCurrentUntilANewerDecisionReplacesIt() {
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        assertTrue(FavoriteRegistry.isCurrent(star))

        FavoriteRegistry.set(Kind.ALBUM, "1", false)
        assertFalse(FavoriteRegistry.isCurrent(star))
    }

    @Test
    fun aRecordIsStillCurrentBeneathAStruckNewerOne() {
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(FavoriteRegistry.set(Kind.ALBUM, "1", false))

        assertTrue(FavoriteRegistry.isCurrent(star))
    }

    @Test
    fun nothingIsCurrentAfterClearing() {
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.clear()

        assertFalse(FavoriteRegistry.isCurrent(star))
    }

    @Test
    fun aWithdrawnRecordIsNotCurrent() {
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.withdraw(star)

        assertFalse(FavoriteRegistry.isCurrent(star))
    }

    @Test
    fun aRefusalPassesThroughAStruckRecordOfTheSameDecision() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.withdraw(FavoriteRegistry.set(Kind.ALBUM, "1", true))
        FavoriteRegistry.strike(FavoriteRegistry.set(Kind.ALBUM, "1", true))

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aQueuedDecisionReplacesAPendingOppositeOne() {
        FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.supersede(Kind.ALBUM, "1", true)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun aQueuedDecisionLeavesAnAcceptedOppositeOneAlone() {
        FavoriteRegistry.accept(FavoriteRegistry.set(Kind.ALBUM, "1", false))
        FavoriteRegistry.supersede(Kind.ALBUM, "1", true)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun aSupersededDecisionRevivesWhenTheServerAcceptsIt() {
        var unstar = FavoriteRegistry.set(Kind.ALBUM, "1", false)
        FavoriteRegistry.supersede(Kind.ALBUM, "1", true)
        FavoriteRegistry.accept(unstar)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", true))
    }

    @Test
    fun anAcceptedDecisionCannotBeWithdrawn() {
        var star = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.accept(star)
        FavoriteRegistry.withdraw(star)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun withdrawingTouchesOnlyItsOwnRecord() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        var retry = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.withdraw(retry)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aMissingRecordIsIgnored() {
        FavoriteRegistry.withdraw(null)
        assertFalse(FavoriteRegistry.isCurrent(null))
        FavoriteRegistry.strike(null)
        FavoriteRegistry.accept(null)

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun aStrikeAfterClearingLeavesTheNewSessionAlone() {
        var stale = FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.clear()
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.strike(stale)

        assertTrue(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun clearingForgetsEverything() {
        FavoriteRegistry.set(Kind.ALBUM, "1", true)
        FavoriteRegistry.clear()

        assertFalse(FavoriteRegistry.resolve(Kind.ALBUM, "1", false))
    }

    @Test
    fun everyMutationTellsTheListener() {
        var fired = 0
        FavoriteRegistry.onChange = Runnable { fired++ }

        var record = FavoriteRegistry.set(Kind.SONG, "1", true)
        assertEquals(1, fired)

        FavoriteRegistry.accept(record)
        assertEquals(2, fired)

        FavoriteRegistry.withdraw(FavoriteRegistry.set(Kind.SONG, "1", false))
        assertEquals(4, fired)

        FavoriteRegistry.strike(FavoriteRegistry.set(Kind.SONG, "1", false))
        assertEquals(6, fired)

        FavoriteRegistry.supersede(Kind.SONG, "1", true)
        assertEquals(7, fired)

        FavoriteRegistry.clear()
        assertEquals(8, fired)
    }

    @Test
    fun aCallWithANullIdOrRecordStaysQuiet() {
        var fired = 0
        FavoriteRegistry.onChange = Runnable { fired++ }

        FavoriteRegistry.set(Kind.ALBUM, null, true)
        FavoriteRegistry.accept(null)
        FavoriteRegistry.strike(null)
        FavoriteRegistry.withdraw(null)
        FavoriteRegistry.supersede(Kind.ALBUM, null, true)

        assertEquals(0, fired)
    }
}
