package com.hereliesaz.illumera.data.trakt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MergedRatingTest {
    @Test fun tmdbAloneIsKept() = assertEquals(7.0, MergedRating.merge(7.0, null, null)!!, 0.0)

    @Test fun traktWithTooFewVotesIsIgnored() =
        assertEquals(7.0, MergedRating.merge(7.0, 9.0, 20)!!, 0.0)

    @Test fun traktAloneCountsOnceItHasEnoughVotes() =
        assertEquals(8.4, MergedRating.merge(null, 8.4, 500)!!, 0.0)

    @Test fun bothAreAveragedAndWeightedByVotes() {
        val low = MergedRating.merge(6.0, 8.0, 100)!!
        val high = MergedRating.merge(6.0, 8.0, 5_000)!!
        assertEquals(true, low in 6.0..8.0 && high in 6.0..8.0 && high > low)
        assertEquals(7.0, high, 0.0)
    }

    @Test fun nothingYieldsNull() = assertNull(MergedRating.merge(null, null, null))

    @Test fun formatsOneDecimal() = assertEquals("7.0", MergedRating.format(7.0))
}
