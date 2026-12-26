package com.ltyksa.gltuschedule.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandNetworkTest {
    @Test fun restoresAfterDelay() {
        val events = mutableListOf<String>()
        assertTrue(IslandNetwork.publishWithPause({ events.add("rule $it") }, { events.add("wait") }) {
            events.add("notify")
        })
        assertEquals(listOf("rule 2", "notify", "wait", "rule 0"), events)
    }

    @Test fun restoresImmediatelyWhenCancelled() {
        val rules = mutableListOf<Int>()
        assertFalse(IslandNetwork.publishWithPause({ rules.add(it) }, { error("unexpected delay") }) { false })
        assertEquals(listOf(2, 0), rules)
    }

    @Test fun restoresEvenWhenPublisherThrows() {
        val rules = mutableListOf<Int>()
        val failure = runCatching {
            IslandNetwork.publishWithPause({ rules.add(it) }, {}) { error("publisher unavailable") }
        }
        assertEquals("publisher unavailable", failure.exceptionOrNull()?.message)
        assertEquals(listOf(2, 0), rules)
    }
}
