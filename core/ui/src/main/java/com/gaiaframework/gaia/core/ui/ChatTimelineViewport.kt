package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Disclosures pause following before changing the height of visible content. */
val LocalChatContentInteraction = staticCompositionLocalOf<() -> Unit> { {} }

data class ChatTimelinePosition(
    val latestRequest: Int = 0,
    val anchorKey: String? = null,
    val anchorIndex: Int? = null,
    val observer: ChatTimelineObserver? = null,
)

data class ChatTimelineObserver(
    val onVisible: (Set<Any>) -> Unit,
    val onLatest: (() -> Unit)? = null,
    val onNearStart: (() -> Unit)? = null,
    val onNearEnd: (() -> Unit)? = null,
    val newMessages: Boolean = false,
)

/** Report stable keys only after a foreground frame, never during initial layout or a fling. */
@Composable
private fun ObserveTimeline(
    list: LazyListState,
    observer: ChatTimelineObserver,
    follow: TimelineFollowing,
) {
    val latest by rememberUpdatedState(observer)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(list, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val layout = list.layoutInfo
                if (list.isScrollInProgress) {
                    emptySet()
                } else {
                    layout.visibleItemsInfo
                        .filter {
                            it.size > 0 && it.offset < layout.viewportEndOffset && it.offset + it.size > layout.viewportStartOffset
                        }.mapTo(linkedSetOf()) { it.key }
                }
            }.collectLatest { keys ->
                withFrameNanos { }
                withFrameNanos { }
                if (keys.isNotEmpty()) {
                    latest.onVisible(keys)
                    follow.prefetch(list, latest)
                }
            }
        }
    }
}

/** Follows streaming until the reader scrolls back; the end anchor handles oversized messages. */
@Composable
fun ChatTimelineViewport(
    conversationKey: String?,
    ready: Boolean,
    modifier: Modifier = Modifier,
    position: ChatTimelinePosition = ChatTimelinePosition(),
    content: LazyListScope.() -> Unit,
) {
    key(conversationKey) { TimelineViewport(ready, modifier, position, position.observer, content) }
}

@Composable
private fun TimelineViewport(
    ready: Boolean,
    modifier: Modifier,
    position: ChatTimelinePosition,
    observer: ChatTimelineObserver?,
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    // Measuring loading placeholders must not clamp the saved history position.
    val loadingList = remember { LazyListState() }
    val following = rememberSaveable { mutableStateOf(true) }
    val resumeAfterUserScroll = remember { mutableStateOf(false) }
    val follow = remember { TimelineFollowing(following, resumeAfterUserScroll) }
    FocusTimelineCitation(list, ready, position, following)
    val scrollIntent =
        remember {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput) {
                        if (available.y > 0f) following.value = false
                        resumeAfterUserScroll.value = available.y < 0f
                        follow.direction = available.y
                    }
                    return Offset.Zero
                }
            }
        }
    val nearBottom = with(LocalDensity.current) { 48.dp.roundToPx() }
    FollowTimeline(list, ready, follow, position.latestRequest, nearBottom)
    if (ready && observer != null) ObserveTimeline(list, observer, follow)
    Box(modifier) {
        CompositionLocalProvider(LocalChatContentInteraction provides { following.value = false }) {
            LazyColumn(
                state = if (ready) list else loadingList,
                modifier = Modifier.fillMaxSize().nestedScroll(scrollIntent),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
                item(key = "timeline-end") { Spacer(Modifier.height(1.dp)) }
            }
        }
        if (ready) LatestButton(observer, following, list, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun FocusTimelineCitation(
    list: LazyListState,
    ready: Boolean,
    position: ChatTimelinePosition,
    following: MutableState<Boolean>,
) {
    var applied by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(ready, position.anchorKey, position.anchorIndex) {
        val key = position.anchorKey ?: return@LaunchedEffect
        val index = position.anchorIndex ?: return@LaunchedEffect
        if (ready && applied != key) {
            following.value = false
            list.scrollToItem(index)
            applied = key
        }
    }
}

private class TimelineFollowing(
    val following: MutableState<Boolean>,
    val resumeAfterUserScroll: MutableState<Boolean>,
) {
    var direction = 0f

    // One adjacent page at most per completed gesture. A layout change, restoration
    // or source preview cannot by itself trigger successive page reads.
    fun prefetch(
        list: LazyListState,
        observer: ChatTimelineObserver,
    ) {
        val intent = direction
        direction = 0f
        val layout = list.layoutInfo
        val first = layout.visibleItemsInfo.firstOrNull()?.index ?: return
        val last = layout.visibleItemsInfo.lastOrNull()?.index ?: return
        when {
            intent > 0f && first <= 3 -> observer.onNearStart?.invoke()
            intent < 0f && last >= layout.totalItemsCount - 5 -> observer.onNearEnd?.invoke()
        }
    }
}

@Composable
private fun FollowTimeline(
    list: LazyListState,
    ready: Boolean,
    follow: TimelineFollowing,
    latestRequest: Int,
    nearBottom: Int,
) {
    val following = follow.following
    FollowLatestRequest(list, following, latestRequest)
    LaunchedEffect(ready) {
        if (ready) {
            snapshotFlow {
                val layout = list.layoutInfo
                Triple(
                    layout.totalItemsCount,
                    layout.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size },
                    layout.viewportEndOffset,
                )
            }.collectLatest {
                // Restored layout can emit while the lazy column is measuring.
                // Scroll only after that frame has completed to avoid reentrant measure.
                withFrameNanos { }

                if (following.value && !list.isScrollInProgress && list.layoutInfo.totalItemsCount > 0) {
                    list.scrollToItem(list.layoutInfo.totalItemsCount - 1)
                }
            }
        }
    }
    ResumeFollowingAfterUserScroll(list, ready, follow, nearBottom)
}

@Composable
private fun ResumeFollowingAfterUserScroll(
    list: LazyListState,
    ready: Boolean,
    follow: TimelineFollowing,
    nearBottom: Int,
) {
    LaunchedEffect(list, ready) {
        if (ready) {
            // A restored/transient layout must not overwrite the saved reading intent.
            // Resume only after an actual gesture toward newer content settles.
            snapshotFlow {
                Triple(follow.resumeAfterUserScroll.value, list.isScrollInProgress, list.isNearEnd(nearBottom))
            }.collectLatest { (requested, scrolling, atBottom) ->
                if (requested && !scrolling) {
                    if (atBottom) follow.following.value = true
                    follow.resumeAfterUserScroll.value = false
                }
            }
        }
    }
}

private fun LazyListState.isNearEnd(threshold: Int): Boolean {
    val last = layoutInfo.visibleItemsInfo.lastOrNull() ?: return false
    return !isScrollInProgress &&
        last.index >= layoutInfo.totalItemsCount - 2 &&
        last.offset + last.size - layoutInfo.viewportEndOffset <= threshold
}

@Composable
private fun FollowLatestRequest(
    list: LazyListState,
    following: MutableState<Boolean>,
    latestRequest: Int,
) {
    var handledRequest by rememberSaveable { mutableStateOf(latestRequest) }
    LaunchedEffect(latestRequest) {
        if (latestRequest != handledRequest) {
            handledRequest = latestRequest
            following.value = true
            if (list.layoutInfo.totalItemsCount > 0) list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1)
        }
    }
}

@Composable
private fun LatestButton(
    observer: ChatTimelineObserver?,
    following: MutableState<Boolean>,
    list: LazyListState,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    if (observer?.onLatest != null) {
        Surface(
            modifier = modifier.padding(12.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            shadowElevation = 3.dp,
        ) {
            TextButton(onClick = observer.onLatest) {
                val label = if (observer.newMessages) R.string.gaia_history_new_messages else R.string.gaia_history_latest
                Text(stringResource(label))
            }
        }
    } else if (!following.value && list.canScrollForward) {
        Surface(
            modifier = modifier.padding(12.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 3.dp,
        ) {
            GaiaIconButton(stringResource(R.string.gaia_scroll_latest), Icons.Outlined.ArrowDownward, {
                following.value = true
                scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1) }
            })
        }
    }
}
