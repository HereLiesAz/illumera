package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.data.taste.Taste

/**
 * What a thumbs vote on a personal row's seed title means for the viewer's verdict (and so for the
 * Trakt rating / hidden state it mirrors). The thumbs are the Like / Don't like verdicts of the card
 * menu, not a separate local-only flag: thumbs up = Like (rating 8), thumbs down = Don't like
 * (rating 2, hidden from recommendations). A Loved seed already counts as approved and stays Loved.
 *
 * [approved]: the seed is a favoured source afterwards. [change]: the verdict must be written;
 * [taste] is the new verdict (null clears it) when [change] is true.
 */
data class SeedVerdict(val approved: Boolean, val change: Boolean, val taste: Taste?) {
    companion object {
        /** Thumbs up pressed. [wasApproved]: the local vote, or an existing Like / Love verdict. */
        fun onApprove(wasApproved: Boolean, current: Taste?): SeedVerdict = when {
            // Pressing it again clears the vote; only a Like is undone (a Love is a stronger statement).
            wasApproved -> SeedVerdict(approved = false, change = current == Taste.LIKE, taste = null)
            current == Taste.LOVE -> SeedVerdict(approved = true, change = false, taste = Taste.LOVE)
            else -> SeedVerdict(approved = true, change = true, taste = Taste.LIKE)
        }

        /** Thumbs down pressed: always Don't like. */
        fun onReject(current: Taste?): SeedVerdict =
            SeedVerdict(approved = false, change = current != Taste.DISLIKE, taste = Taste.DISLIKE)

        /** Seeds whose thumbs-up shows filled: the local votes plus every Like / Love verdict. */
        fun approvedSeeds(local: Set<String>, tastes: Map<String, com.hereliesaz.illumera.data.taste.TasteEntry>): Set<String> =
            local + tastes.values.filter { it.taste == Taste.LIKE || it.taste == Taste.LOVE }
                .map { it.id.substringBefore(':') }.filter { it.startsWith("tt") }
    }
}
