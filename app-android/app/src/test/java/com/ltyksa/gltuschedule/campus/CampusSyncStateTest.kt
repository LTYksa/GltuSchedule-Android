package com.ltyksa.gltuschedule.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusSyncStateTest {
    @Test
    fun defaultQueueUsesFullSyncOrder() {
        assertEquals(
            listOf(Service.EXAMS, Service.GRADES, Service.CREDITS),
            CampusSyncState.Idle.items.map { it.service },
        )
    }

    @Test
    fun activeAndReviewStatesAreNotFinished() {
        val active = CampusSyncState(active = true)
        val waiting = CampusSyncState(
            items = Service.entries.map { service ->
                SyncItem(
                    service,
                    if (service == Service.EXAMS) SyncItemState.WAITING_REVIEW else SyncItemState.PENDING,
                )
            },
        )

        assertFalse(active.finished)
        assertFalse(waiting.finished)
    }

    @Test
    fun completedAndFailedItemsFinishQueue() {
        val state = CampusSyncState(
            items = Service.entries.mapIndexed { index, service ->
                SyncItem(service, if (index == 0) SyncItemState.FAILED else SyncItemState.SUCCESS)
            },
        )

        assertTrue(state.finished)
        assertEquals(1, state.failed)
        assertEquals(3, state.completed)
    }

    @Test
    fun manuallyMarkedTimetableAndGradeIncludedCreditsAreTerminal() {
        val state = CampusSyncState(
            items = listOf(
                SyncItem(Service.EXAMS, SyncItemState.SUCCESS),
                SyncItem(Service.GRADES, SyncItemState.SUCCESS),
                SyncItem(Service.CREDITS, SyncItemState.INCLUDED_WITH_GRADES),
            ),
        )

        assertTrue(state.finished)
        assertEquals(0, state.failed)
    }
}
