package dev.dimension.flare.ui.screen.compose

import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.model.UiHandle
import dev.dimension.flare.ui.model.UiProfile
import dev.dimension.flare.ui.model.createSampleUser
import dev.dimension.flare.ui.render.toUiPlainText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeAccountSummaryTest {
    private fun profile(
        id: String,
        rawHandle: String,
        host: String,
        displayOverride: String? = null,
        name: String = rawHandle,
    ): UiProfile =
        createSampleUser().copy(
            key = MicroBlogKey(id, host),
            handle = UiHandle(raw = rawHandle, host = host, displayOverride = displayOverride),
            nameInternal = name.toUiPlainText(),
        )

    @Test
    fun emptySelectionReturnsFallbackAndNoAvatars() {
        val summary =
            formatComposeAccountSummary(
                selectedProfiles = emptyList(),
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { first, total -> "$first ($total accounts)" },
            )

        assertTrue(summary.visibleAvatars.isEmpty())
        assertEquals(0, summary.overflowCount)
        assertEquals("Select posting accounts", summary.label)
    }

    @Test
    fun singleAccountReturnsFullDisplayHandle() {
        val misskey = profile("1", "tlaster", "misskey.io")
        val bluesky = profile("2", "flareapp.bsky.social", "bsky.social", displayOverride = "@flareapp.bsky.social")

        val misskeySummary =
            formatComposeAccountSummary(
                selectedProfiles = listOf(misskey),
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { first, total -> "$first ($total accounts)" },
            )
        val blueskySummary =
            formatComposeAccountSummary(
                selectedProfiles = listOf(bluesky),
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { first, total -> "$first ($total accounts)" },
            )

        assertEquals(listOf(misskey), misskeySummary.visibleAvatars)
        assertEquals(0, misskeySummary.overflowCount)
        assertEquals("@tlaster@misskey.io", misskeySummary.label)
        assertEquals("@flareapp.bsky.social", blueskySummary.label)
    }

    @Test
    fun twoAccountsWithDistinctUsernamesReturnsShortLabels() {
        val first = profile("1", "tlaster", "misskey.io")
        val second = profile("2", "shinobu_dev", "mastodon.social")

        val summary =
            formatComposeAccountSummary(
                selectedProfiles = listOf(first, second),
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { handle, total -> "$handle ($total accounts)" },
            )

        assertEquals(listOf(first, second), summary.visibleAvatars)
        assertEquals(0, summary.overflowCount)
        assertEquals("@tlaster · @shinobu_dev", summary.label)
    }

    @Test
    fun twoAccountsWithSameUsernameDifferentHostsFallsBackToFullDisplay() {
        val first = profile("1", "tlaster", "misskey.io")
        val second = profile("2", "tlaster", "mastodon.social")

        val summary =
            formatComposeAccountSummary(
                selectedProfiles = listOf(first, second),
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { handle, total -> "$handle ($total accounts)" },
            )

        assertEquals("@tlaster@misskey.io · @tlaster@mastodon.social", summary.label)
    }

    @Test
    fun sixAccountsCapsVisibleAvatarsAtThreeWithOverflowThreeAndFormattedLabel() {
        val accounts =
            listOf(
                profile("1", "tlaster", "misskey.io"),
                profile("2", "shinobu_dev", "mastodon.social"),
                profile("3", "flareapp.bsky.social", "bsky.social", displayOverride = "@flareapp.bsky.social"),
                profile("4", "neko_lens", "mstdn.jp"),
                profile("5", "kuro_notes", "misskey.design"),
                profile("6", "pixel_daily", "pixelfed.social"),
            )

        val summary =
            formatComposeAccountSummary(
                selectedProfiles = accounts,
                selectAccountsFallback = "Select posting accounts",
                multiSummaryFormat = { handle, total -> "$handle ($total accounts)" },
            )

        assertEquals(accounts.take(3), summary.visibleAvatars)
        assertEquals(3, summary.overflowCount)
        assertEquals("@tlaster (6 accounts)", summary.label)
    }

    @Test
    fun orderAccountsForPickerPinsInitialSelectedFirstPreservingRelativeOrder() {
        val a1 = profile("1", "alpha", "a.social")
        val a2 = profile("2", "beta", "b.social")
        val a3 = profile("3", "gamma", "c.social")
        val a4 = profile("4", "delta", "d.social")

        val ordered =
            orderAccountsForPicker(
                accounts = listOf(a1, a2, a3, a4),
                initialSelectedKeys = setOf(a2.key, a4.key),
            )

        assertEquals(listOf(a2, a4, a1, a3), ordered)
    }

    @Test
    fun applySingleAccountSelectionNeverDropsCountToZero() {
        val k1 = MicroBlogKey("1", "misskey.io")
        val k2 = MicroBlogKey("2", "mastodon.social")
        val k3 = MicroBlogKey("3", "bsky.social")
        val active = linkedSetOf(k1, k2)
        val toggle: (MicroBlogKey) -> Unit = { key ->
            if (key in active) {
                check(active.size > 1) { "Cannot deselect last account" }
                active.remove(key)
            } else {
                active.add(key)
            }
        }

        // Switch from [k1, k2] to unselected k3
        applySingleAccountSelection(k3, active.toSet(), toggle)
        assertEquals(setOf(k3), active)

        // Switching to already-sole k3 is a safe no-op
        applySingleAccountSelection(k3, active.toSet(), toggle)
        assertEquals(setOf(k3), active)

        // Add k1 then switch from [k3, k1] to already-selected k1
        active.add(k1)
        applySingleAccountSelection(k1, active.toSet(), toggle)
        assertEquals(setOf(k1), active)
    }

    @Test
    fun applySelectAllAndKeepFirstRespectSelectionInvariants() {
        val k1 = MicroBlogKey("1", "misskey.io")
        val k2 = MicroBlogKey("2", "mastodon.social")
        val k3 = MicroBlogKey("3", "bsky.social")
        val active = linkedSetOf(k1)
        val toggle: (MicroBlogKey) -> Unit = { key ->
            if (key in active) {
                check(active.size > 1) { "Cannot deselect last account" }
                active.remove(key)
            } else {
                active.add(key)
            }
        }

        applySelectAllAccounts(listOf(k1, k2, k3), active.toSet(), toggle)
        assertEquals(setOf(k1, k2, k3), active)

        applyKeepFirstAccount(active.toList(), toggle)
        assertEquals(setOf(k1), active)
    }

    @Test
    fun composeCharacterProgressClampsAndHandlesNullOrNonPositiveMaxLength() {
        assertNull(composeCharacterProgress(remaining = 100, maxLength = null))
        assertNull(composeCharacterProgress(remaining = 100, maxLength = 0))
        assertNull(composeCharacterProgress(remaining = 100, maxLength = -10))
        assertEquals(0f, composeCharacterProgress(remaining = 500, maxLength = 500)!!, 0.0001f)
        assertEquals(0.5f, composeCharacterProgress(remaining = 250, maxLength = 500)!!, 0.0001f)
        assertEquals(1f, composeCharacterProgress(remaining = 0, maxLength = 500)!!, 0.0001f)
        assertEquals(1f, composeCharacterProgress(remaining = -25, maxLength = 500)!!, 0.0001f)
        assertEquals(0f, composeCharacterProgress(remaining = 520, maxLength = 500)!!, 0.0001f)
    }
}
