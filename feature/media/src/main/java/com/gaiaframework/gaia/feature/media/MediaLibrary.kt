package com.gaiaframework.gaia.feature.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
private fun MediaHeader(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.gaia_media_media), style = MaterialTheme.typography.headlineMedium)
            Text(
                pluralStringResource(R.plurals.gaia_media_items, state.items.size, state.items.size),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        TextButton(onClick = {
            onAction(MediaAction.ToggleLayout)
        }) { Text(if (state.grid) stringResource(R.string.gaia_media_list) else stringResource(R.string.gaia_media_grid)) }
    }
}

@Composable
internal fun MediaLibrary(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
    creation: MediaCreationViewModel? = null,
) {
    LazyVerticalGrid(
        columns = if (state.grid) GridCells.Adaptive(150.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaHeader(state, onAction)
                creation?.let { CreationToolbar(it) }
                MediaLibraryFilters(state, onAction)
            }
        }
        items(state.items, key = MediaItem::id) { item ->
            if (state.grid) MediaTile(item, onAction) else MediaRow(item, onAction)
        }
        item(span = { GridItemSpan(maxLineSpan) }) { MediaLibraryFooter(state, onAction) }
    }
}

@Composable
private fun MediaLibraryFilters(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 840.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { MediaSearch(state, onAction) }
                Box(Modifier.weight(1f)) { MediaTypeFilter(state, onAction) }
                Box(Modifier.weight(1f)) { MediaSortOrder(state.oldestFirst) { onAction(MediaAction.Sort(it)) } }
            }
        } else {
            CompactMediaFilters(state, onAction)
        }
    }
}

@Composable
private fun CompactMediaFilters(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { MediaSearch(state, onAction) }
            FilledTonalIconToggleButton(checked = expanded, onCheckedChange = { expanded = it }) {
                Icon(Icons.Outlined.Tune, stringResource(R.string.media_filters_and_sort))
            }
        }
        if (expanded) {
            MediaTypeFilter(state, onAction)
            MediaSortOrder(state.oldestFirst) { onAction(MediaAction.Sort(it)) }
        } else if (state.type != null || state.oldestFirst) {
            TextButton(onClick = { expanded = true }) {
                Text(
                    listOfNotNull(
                        state.type?.replaceFirstChar(Char::uppercase),
                        stringResource(
                            if (state.oldestFirst) R.string.media_oldest_first else R.string.media_newest_first,
                        ),
                    ).joinToString(" · "),
                )
            }
        }
    }
}

@Composable
private fun MediaSearch(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        state.query,
        { onAction(MediaAction.Search(it)) },
        singleLine = true,
        leadingIcon =
            if (LocalDensity.current.fontScale <= 1.1f) {
                { Icon(Icons.Outlined.Search, null) }
            } else {
                null
            },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        trailingIcon = {
            if (state.query.isNotEmpty()) {
                GaiaIconButton(
                    stringResource(R.string.media_clear_search),
                    Icons.Outlined.Close,
                    { onAction(MediaAction.Search("")) },
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.media_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun MediaTypeFilter(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    GaiaChoicePicker(
        stringResource(R.string.media_type),
        state.type.orEmpty(),
        listOf(
            GaiaChoice("", stringResource(R.string.media_all)),
            GaiaChoice("image", stringResource(R.string.media_images)),
            GaiaChoice("document", stringResource(R.string.media_documents)),
            GaiaChoice("file", stringResource(R.string.media_files)),
            GaiaChoice("audio", stringResource(R.string.media_audio)),
            GaiaChoice("video", stringResource(R.string.media_video)),
        ),
    ) { onAction(MediaAction.Filter(it.ifEmpty { null })) }
}

@Composable
private fun MediaSortOrder(
    oldestFirst: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val options = listOf(false to R.string.media_newest_first, true to R.string.media_oldest_first)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (oldest, label) ->
            SegmentedButton(
                selected = oldestFirst == oldest,
                onClick = { onSelect(oldest) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun MediaLibraryFooter(
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    when {
        state.loading || state.loadingMore ->
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
        state.pageError ->
            MediaError(stringResource(R.string.media_page_error)) {
                onAction(if (state.nextCursor == null) MediaAction.Refresh else MediaAction.LoadMore)
            }
        state.nextCursor != null ->
            TextButton(
                onClick = { onAction(MediaAction.LoadMore) },
            ) { Text(stringResource(R.string.media_load_more)) }
        state.items.isEmpty() -> MediaEmpty(state) { onAction(MediaAction.ClearFilters) }
    }
}

@Composable
private fun MediaTile(
    item: MediaItem,
    onAction: (MediaAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.clickable { onAction(MediaAction.Select(item)) }) {
        val preview = if (item.music) Modifier.heightIn(max = 192.dp) else Modifier
        Box(preview.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            MediaPreview(item, if (item.type == "image") Modifier.fillMaxWidth() else Modifier.matchParentSize())
        }
        Text(
            item.libraryTitle(),
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp),
        )
        DetailsButton(item, onAction)
    }
}

@Composable
private fun MediaRow(
    item: MediaItem,
    onAction: (MediaAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().clickable { onAction(MediaAction.Select(item)) }) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaPreview(item, Modifier.weight(0.35f).heightIn(min = 96.dp, max = 140.dp))
            Column(modifier = Modifier.weight(0.65f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.libraryTitle(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.type.replaceFirstChar(Char::uppercase))
                item.createdAt?.let { Text(mediaDisplayTime(it), style = MaterialTheme.typography.bodySmall) }
                DetailsButton(item, onAction)
            }
        }
    }
}

@Composable
private fun DetailsButton(
    item: MediaItem,
    onAction: (MediaAction) -> Unit,
) {
    val label = stringResource(R.string.media_view_named_details, item.libraryTitle())
    TextButton(
        onClick = { onAction(MediaAction.Select(item)) },
        modifier = Modifier.semantics { contentDescription = label },
    ) { Text(stringResource(R.string.media_view_details)) }
}

@Composable
private fun MediaError(
    message: String,
    retry: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Button(onClick = retry) { Text(stringResource(R.string.gaia_media_try_again)) }
    }
}

@Composable
private fun MediaEmpty(
    state: MediaUiState,
    clearFilters: () -> Unit,
) {
    val filtered = state.query.isNotBlank() || state.type != null
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(if (filtered) R.string.media_no_matches else R.string.gaia_media_generated_and_uploaded_media_will_appear_here))
        if (filtered) TextButton(onClick = clearFilters) { Text(stringResource(R.string.media_clear_filters)) }
    }
}
