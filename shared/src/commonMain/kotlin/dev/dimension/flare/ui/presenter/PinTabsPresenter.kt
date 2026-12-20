package dev.dimension.flare.ui.presenter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.dimension.flare.data.model.tab.TimelineResolver
import dev.dimension.flare.data.model.tab.UiTimelineTabItem
import dev.dimension.flare.data.repository.SettingsRepository
import dev.dimension.flare.data.repository.hasActiveSystemHomeMixedTimeline
import dev.dimension.flare.data.repository.normalizeSystemHomeMixedTimeline
import dev.dimension.flare.di.koinInject
import dev.dimension.flare.ui.model.UiState
import dev.dimension.flare.ui.model.collectAsUiState
import dev.dimension.flare.ui.model.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

public class PinTabs<T> internal constructor(
    private val pinnedIds: Set<String>,
    private val itemId: (T) -> String,
) {
    public fun contains(item: T): Boolean = itemId(item) in pinnedIds
}

public abstract class PinTabsPresenter<T> : PresenterBase<PinTabsPresenter.State<T>>() {
    private val settingsRepository by koinInject<SettingsRepository>()
    private val timelineResolver by koinInject<TimelineResolver>()
    private val appScope: CoroutineScope by koinInject()

    public interface State<T> {
        public val pins: UiState<PinTabs<T>>

        public fun pinTab(item: T)

        public fun pinTabs(items: List<T>)

        public fun unpinTab(item: T)

        public fun timelineTabItem(item: T): UiTimelineTabItem
    }

    @Composable
    override fun body(): State<T> {
        val tabSettings by settingsRepository.tabSettingsV2.collectAsUiState()
        val pins =
            tabSettings.map {
                PinTabs(
                    pinnedIds = it.homeSlots.mapTo(mutableSetOf()) { slot -> slot.id },
                    itemId = ::getTimelineTabItemId,
                )
            }

        return object : State<T> {
            override val pins = pins

            override fun pinTab(item: T) {
                pinTabs(listOf(item))
            }

            override fun pinTabs(items: List<T>) {
                if (items.isEmpty()) return
                appScope.launch {
                    settingsRepository.updateTabSettingsV2 {
                        val existingIds = homeSlots.mapTo(mutableSetOf()) { it.id }
                        val newSlots =
                            items
                                .map { getTimelineTabItem(it) }
                                .distinctBy { it.id }
                                .filter { it.id !in existingIds }
                                .map { timelineResolver.toSlot(it) }
                        if (newSlots.isEmpty()) {
                            return@updateTabSettingsV2 this
                        }
                        copy(
                            homeSlots =
                                (homeSlots + newSlots)
                                    .normalizeSystemHomeMixedTimeline(
                                        enabled = homeSlots.hasActiveSystemHomeMixedTimeline(),
                                    ),
                        )
                    }
                }
            }

            override fun unpinTab(item: T) {
                appScope.launch {
                    settingsRepository.updateTabSettingsV2 {
                        val tabItemId = getTimelineTabItemId(item)
                        val remaining = homeSlots.filterNot { it.id == tabItemId }
                        if (remaining.size == homeSlots.size) {
                            return@updateTabSettingsV2 this
                        }
                        copy(
                            homeSlots =
                                remaining.normalizeSystemHomeMixedTimeline(
                                    enabled = remaining.hasActiveSystemHomeMixedTimeline(),
                                ),
                        )
                    }
                }
            }

            override fun timelineTabItem(item: T): UiTimelineTabItem = getTimelineTabItem(item)
        }
    }

    protected abstract fun getTimelineTabItem(item: T): UiTimelineTabItem

    protected open fun getTimelineTabItemId(item: T): String = getTimelineTabItem(item).id
}
