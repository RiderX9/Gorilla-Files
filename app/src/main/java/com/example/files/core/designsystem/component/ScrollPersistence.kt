package com.example.files.core.designsystem.component

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

@Stable
class PersistedScrollPosition(
    var index: Int = 0,
    var offset: Int = 0
) {
    fun reset() {
        index = 0
        offset = 0
    }
}

@Composable
fun rememberPersistedLazyListState(
    saved: PersistedScrollPosition,
    hasItems: Boolean
): LazyListState {
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = saved.index,
        initialFirstVisibleItemScrollOffset = saved.offset
    )
    LaunchedEffect(state, saved, hasItems) {
        if (!hasItems) return@LaunchedEffect
        val targetIndex = saved.index
        val targetOffset = saved.offset
        val total = snapshotFlow { state.layoutInfo.totalItemsCount }
            .first { it > 0 }
        if ((targetIndex > 0 || targetOffset > 0) &&
            state.firstVisibleItemIndex == 0 &&
            state.firstVisibleItemScrollOffset == 0
        ) {
            state.scrollToItem(targetIndex.coerceAtMost(total - 1), targetOffset)
        }
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (idx, off) ->
                saved.index = idx
                saved.offset = off
            }
    }
    return state
}

@Composable
fun rememberPersistedLazyGridState(
    saved: PersistedScrollPosition,
    hasItems: Boolean
): LazyGridState {
    val state = rememberLazyGridState(
        initialFirstVisibleItemIndex = saved.index,
        initialFirstVisibleItemScrollOffset = saved.offset
    )
    LaunchedEffect(state, saved, hasItems) {
        if (!hasItems) return@LaunchedEffect
        val targetIndex = saved.index
        val targetOffset = saved.offset
        val total = snapshotFlow { state.layoutInfo.totalItemsCount }
            .first { it > 0 }
        if ((targetIndex > 0 || targetOffset > 0) &&
            state.firstVisibleItemIndex == 0 &&
            state.firstVisibleItemScrollOffset == 0
        ) {
            state.scrollToItem(targetIndex.coerceAtMost(total - 1), targetOffset)
        }
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (idx, off) ->
                saved.index = idx
                saved.offset = off
            }
    }
    return state
}
