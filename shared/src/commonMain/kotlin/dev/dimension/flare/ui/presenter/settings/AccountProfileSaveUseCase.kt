package dev.dimension.flare.ui.presenter.settings

import dev.dimension.flare.common.InAppNotification
import dev.dimension.flare.common.Message
import dev.dimension.flare.data.datasource.microblog.account.AccountProfileDraft
import dev.dimension.flare.data.datasource.microblog.account.AccountProfileEditor
import dev.dimension.flare.data.datasource.microblog.account.AccountProfileSubmission
import dev.dimension.flare.data.repository.DebugRepository
import dev.dimension.flare.model.MicroBlogKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AccountProfileSaveUseCase(
    private val scope: CoroutineScope,
    private val inAppNotification: InAppNotification,
    private val notificationDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private data class SaveRequest(
        val accountKey: MicroBlogKey,
        val editor: AccountProfileEditor,
        val initialDraft: AccountProfileDraft,
        val submission: AccountProfileSubmission,
    )

    private val dispatchChannel = Channel<SaveRequest>(Channel.UNLIMITED)

    init {
        scope.launch {
            val inFlightByAccount = mutableMapOf<MicroBlogKey, Job>()
            for (request in dispatchChannel) {
                inFlightByAccount.entries.removeAll { !it.value.isActive }
                val previous = inFlightByAccount[request.accountKey]
                val job =
                    scope.launch(start = CoroutineStart.LAZY) {
                        previous?.join()
                        executeSave(request)
                    }
                inFlightByAccount[request.accountKey] = job
                job.start()
            }
        }
    }

    operator fun invoke(
        accountKey: MicroBlogKey,
        editor: AccountProfileEditor,
        initialDraft: AccountProfileDraft,
        submission: AccountProfileSubmission,
    ): Boolean {
        if (!scope.isActive) return false
        return dispatchChannel
            .trySend(
                SaveRequest(
                    accountKey = accountKey,
                    editor = editor,
                    initialDraft = initialDraft,
                    submission = submission,
                ),
            ).isSuccess
    }

    private suspend fun executeSave(request: SaveRequest) {
        try {
            notifySafely { inAppNotification.onProgress(Message.AccountEdit, 0, 1) }
            request.editor.saveProfile(request.initialDraft, request.submission)
            notifySafely { inAppNotification.onSuccess(Message.AccountEdit) }
        } catch (timeout: TimeoutCancellationException) {
            DebugRepository.error(timeout)
            notifySafely { inAppNotification.onError(Message.AccountEdit, timeout) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            DebugRepository.error(error)
            notifySafely { inAppNotification.onError(Message.AccountEdit, error) }
        }
    }

    private suspend fun notifySafely(block: () -> Unit) {
        try {
            withContext(notificationDispatcher) {
                block()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            DebugRepository.error(error)
        }
    }
}
