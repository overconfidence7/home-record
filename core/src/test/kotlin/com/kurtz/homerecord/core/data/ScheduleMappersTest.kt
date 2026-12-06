package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.ScheduleEntry
import org.junit.Test
import java.time.LocalDate

/** AC-F41: Today and Schedule read scheduled days as the ScheduleEntry domain model. */
class ScheduleMappersTest {
    // AC-F41
    @Test fun assignmentRowMapsToTheDomainModel() {
        val row = AssignmentEntity("a1", "j1", "m1", "2026-11-05", createdAt = 1, updatedAt = 2)
        assertThat(row.toScheduleEntry()).isEqualTo(ScheduleEntry("a1", "j1", "m1", LocalDate.of(2026, 11, 5)))
    }

    // AC-F41: oldest-created first, and a row whose date does not parse is left off rather than breaking the screen.
    @Test fun entriesAreOrderedByCreationAndBadDatesDropped() {
        val rows = listOf(
            AssignmentEntity("late", "j1", "m1", "2026-11-06", createdAt = 5, updatedAt = 5),
            AssignmentEntity("bad", "j1", "m1", "next week", createdAt = 1, updatedAt = 1),
            AssignmentEntity("early", "j2", "m1", "2026-11-05", createdAt = 2, updatedAt = 2),
        )
        assertThat(rows.toScheduleEntries().map { it.id }).containsExactly("early", "late").inOrder()
    }
}
