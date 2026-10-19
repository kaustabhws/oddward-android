package com.oddward.app.discovery

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocationGatewayTest {
    @Test fun fastestUsableProviderWinsAndCancelsTheSlowerRequest() = runTest {
        var cancelled=false
        val point=Coordinates(26.1,91.7)
        val fix=firstLocation(listOf({ try { awaitCancellation() } finally { cancelled=true } }, { delay(10); point }))
        assertEquals(point,fix); assertEquals(10,testScheduler.currentTime); assertTrue(cancelled)
    }
    @Test fun unavailableOrFailingProvidersDoNotPreventAFallbackFix() = runTest {
        val point=Coordinates(26.1,91.7)
        assertEquals(point,firstLocation(listOf({ null }, { error("Service unavailable") }, { delay(20); point })))
        assertNull(firstLocation(listOf({ null }, { null }))); assertNull(firstLocation(emptyList()))
    }
    @Test fun leavingTheScreenCancelsEveryOutstandingProvider() = runTest {
        var stopped=0
        val job=launch { firstLocation(List(2) { { try { awaitCancellation() } finally { stopped++ } } }) }
        runCurrent(); job.cancelAndJoin(); assertEquals(2,stopped)
    }
}
