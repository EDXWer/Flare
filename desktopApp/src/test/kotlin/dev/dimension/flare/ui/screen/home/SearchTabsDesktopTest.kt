package dev.dimension.flare.ui.screen.home

import dev.dimension.flare.data.datasource.microblog.SearchTabFilterOption
import dev.dimension.flare.data.datasource.microblog.SearchTabKind
import dev.dimension.flare.ui.model.UiHashtag
import dev.dimension.flare.ui.model.UiText
import dev.dimension.flare.ui.presenter.home.SearchTabDescriptor
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTabsDesktopTest {
    @Test
    fun normalizeSearchQueryTrimsSurroundingWhitespace() {
        assertEquals("", normalizeSearchQuery("   \t\n  "))
        assertEquals("flare", normalizeSearchQuery("  flare  "))
    }

    @Test
    fun tabAndFilterBarVisibilityRequiresMoreThanOneOption() {
        assertFalse(shouldShowSearchTabStrip(0))
        assertFalse(shouldShowSearchTabStrip(1))
        assertTrue(shouldShowSearchTabStrip(2))

        assertFalse(shouldShowSearchFilterMenu(0))
        assertFalse(shouldShowSearchFilterMenu(1))
        assertTrue(shouldShowSearchFilterMenu(2))

        assertFalse(shouldShowSearchTabBar(tabCount = 0, filterCount = 0))
        assertFalse(shouldShowSearchTabBar(tabCount = 1, filterCount = 0))
        assertFalse(shouldShowSearchTabBar(tabCount = 1, filterCount = 1))
        assertTrue(shouldShowSearchTabBar(tabCount = 2, filterCount = 0))
        assertTrue(shouldShowSearchTabBar(tabCount = 2, filterCount = 1))
        assertTrue(shouldShowSearchTabBar(tabCount = 1, filterCount = 2))
        assertTrue(shouldShowSearchTabBar(tabCount = 3, filterCount = 3))
    }

    @Test
    fun resolveSelectedSearchTabMatchesIdOrFallsBackToFirst() {
        val top = SearchTabDescriptor(id = "top", title = UiText.Raw("Top"), kind = SearchTabKind.Timeline)
        val users = SearchTabDescriptor(id = "users", title = UiText.Raw("Users"), kind = SearchTabKind.Users)
        val tabs = listOf(top, users)

        assertNull(resolveSelectedSearchTab(emptyList(), "top"))
        assertEquals(top, resolveSelectedSearchTab(tabs, null))
        assertEquals(top, resolveSelectedSearchTab(tabs, "missing"))
        assertEquals(users, resolveSelectedSearchTab(tabs, "users"))
    }

    @Test
    fun resolveSelectedSearchFilterMatchesIdOrFallsBackToFirst() {
        val newest = SearchTabFilterOption(id = "date_desc", title = UiText.Raw("Newest"))
        val popular = SearchTabFilterOption(id = "popular", title = UiText.Raw("Popular"))
        val filters = persistentListOf(newest, popular)

        assertNull(resolveSelectedSearchFilter(emptyList(), "popular"))
        assertEquals(newest, resolveSelectedSearchFilter(filters, null))
        assertEquals(newest, resolveSelectedSearchFilter(filters, "missing"))
        assertEquals(popular, resolveSelectedSearchFilter(filters, "popular"))
    }

    @Test
    fun resolveSearchEmptyMessagePrioritizesUnavailableOverEmpty() {
        assertNull(resolveSearchEmptyMessage(isSearchUnavailable = false, isSelectedTabEmpty = false))
        assertEquals(
            SearchEmptyMessage.Empty,
            resolveSearchEmptyMessage(isSearchUnavailable = false, isSelectedTabEmpty = true),
        )
        assertEquals(
            SearchEmptyMessage.Unavailable,
            resolveSearchEmptyMessage(isSearchUnavailable = true, isSelectedTabEmpty = false),
        )
        assertEquals(
            SearchEmptyMessage.Unavailable,
            resolveSearchEmptyMessage(isSearchUnavailable = true, isSelectedTabEmpty = true),
        )
    }

    @Test
    fun formatHashtagSubtitleOmitsBlankAndDuplicateDescriptions() {
        assertNull(formatHashtagSubtitle(UiHashtag(hashtag = "cats", description = null, searchContent = "#cats")))
        assertNull(formatHashtagSubtitle(UiHashtag(hashtag = "cats", description = "   ", searchContent = "#cats")))
        assertNull(formatHashtagSubtitle(UiHashtag(hashtag = "cats", description = " cats ", searchContent = "#cats")))
        assertEquals(
            "猫",
            formatHashtagSubtitle(UiHashtag(hashtag = "cats", description = "  猫  ", searchContent = "#cats")),
        )
    }

    @Test
    fun suggestionSectionsForEmptyQueryOrderProfilesThenKeywordsWithClearAll() {
        assertEquals(
            emptyList<SearchSuggestionSection>(),
            buildSearchSuggestionSections(
                draftQuery = "   ",
                recentProfilesCount = 0,
                recentKeywordsCount = 0,
                suggestedHashtagsCount = 2,
                suggestedUsersCount = 2,
                isLoadingSuggestions = true,
                canSuggest = true,
                canSearch = true,
            ),
        )

        assertEquals(
            listOf(
                SearchSuggestionSection(SearchSuggestionSectionKind.RecentProfiles, showClearAll = true),
                SearchSuggestionSection(SearchSuggestionSectionKind.RecentKeywords, showClearAll = true),
            ),
            buildSearchSuggestionSections(
                draftQuery = "",
                recentProfilesCount = 2,
                recentKeywordsCount = 3,
                suggestedHashtagsCount = 4,
                suggestedUsersCount = 5,
                isLoadingSuggestions = true,
                canSuggest = true,
                canSearch = true,
            ),
        )
    }

    @Test
    fun suggestionSectionsForNonEmptyQueryOrderSectionsAndHideClearAll() {
        assertEquals(
            listOf(
                SearchSuggestionSection(SearchSuggestionSectionKind.SearchAction, showClearAll = false),
                SearchSuggestionSection(SearchSuggestionSectionKind.RecentProfiles, showClearAll = false),
                SearchSuggestionSection(SearchSuggestionSectionKind.RecentKeywords, showClearAll = false),
                SearchSuggestionSection(SearchSuggestionSectionKind.SuggestedHashtags, showClearAll = false, showLoading = true),
                SearchSuggestionSection(SearchSuggestionSectionKind.SuggestedUsers, showClearAll = false),
            ),
            buildSearchSuggestionSections(
                draftQuery = "  cat  ",
                recentProfilesCount = 1,
                recentKeywordsCount = 2,
                suggestedHashtagsCount = 1,
                suggestedUsersCount = 2,
                isLoadingSuggestions = true,
                canSuggest = true,
                canSearch = true,
            ),
        )

        assertEquals(
            listOf(
                SearchSuggestionSection(SearchSuggestionSectionKind.SearchAction, showClearAll = false),
                SearchSuggestionSection(SearchSuggestionSectionKind.SuggestedHashtags, showClearAll = false, showLoading = true),
            ),
            buildSearchSuggestionSections(
                draftQuery = "cat",
                recentProfilesCount = 0,
                recentKeywordsCount = 0,
                suggestedHashtagsCount = 0,
                suggestedUsersCount = 0,
                isLoadingSuggestions = true,
                canSuggest = true,
                canSearch = true,
            ),
        )

        assertEquals(
            listOf(
                SearchSuggestionSection(SearchSuggestionSectionKind.RecentProfiles, showClearAll = false),
            ),
            buildSearchSuggestionSections(
                draftQuery = "cat",
                recentProfilesCount = 1,
                recentKeywordsCount = 0,
                suggestedHashtagsCount = 0,
                suggestedUsersCount = 0,
                isLoadingSuggestions = true,
                canSuggest = false,
                canSearch = false,
            ),
        )
    }
}
