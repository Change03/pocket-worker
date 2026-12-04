package dev.pocketworker.agent

import dev.pocketworker.agent.core.network.NetworkPolicy
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NetworkPolicyTest {
    @Test fun pollingSlowsAndRespectsServerHints() {
        assertEquals(15_000L,NetworkPolicy.poll(0,1))
        assertEquals(30_000L,NetworkPolicy.poll(1,15))
        assertEquals(60_000L,NetworkPolicy.poll(3,15))
        assertEquals(60_000L,NetworkPolicy.poll(0,60))
    }
    @Test fun reconnectHasJitterAndABoundedDelay() {
        val rng=Random(7)
        assertEquals(2000L,NetworkPolicy.reconnect(0,rng))
        assertTrue((0..100).all { NetworkPolicy.reconnect(3,rng) in 8000L..16000L })
        val capped=(0..50).map { NetworkPolicy.reconnect(100,rng) }
        assertTrue(capped.all { it in 150000L..300000L })
        assertTrue(capped.distinct().size>1)
    }
}
