package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
fun GaiaCatalogGrid(
    showingDetail: Boolean,
    content: LazyGridScope.() -> Unit,
) {
    val catalogScroll = rememberLazyGridState()
    val scroll = if (showingDetail) rememberLazyGridState() else catalogScroll
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val width = if (showingDetail) Modifier.widthIn(max = 840.dp) else Modifier
        key(showingDetail) {
            LazyVerticalGrid(
                columns =
                    if (showingDetail) {
                        GridCells.Fixed(1)
                    } else {
                        GridCells.Adaptive(
                            360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                        )
                    },
                state = scroll,
                modifier = width.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}
