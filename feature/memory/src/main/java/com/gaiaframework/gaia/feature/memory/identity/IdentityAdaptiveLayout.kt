package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
internal fun IdentityGrid(
    tab: Int,
    listState: LazyGridState,
    content: LazyGridScope.(Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val expanded = maxWidth >= 840.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (expanded && tab == 1) 2 else 1),
            state = listState,
            modifier = Modifier.widthIn(max = 1280.dp).fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content(expanded)
        }
    }
}

internal fun LazyGridScope.full(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.fillMaxWidth()) { content() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IdentityTabs(
    selected: Int,
    choose: (Int) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = selected, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        listOf("Overview", "Journal", "Changes").forEachIndexed { index, label ->
            Tab(selected = index == selected, onClick = { choose(index) }, text = { Text(label) })
        }
    }
}
