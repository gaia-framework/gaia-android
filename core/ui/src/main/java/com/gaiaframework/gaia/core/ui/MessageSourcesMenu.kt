package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.gaiaframework.gaia.core.model.MessageWebSources

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageSourcesMenu(
    sources: MessageWebSources?,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val pages = remember(sources) { sources.displayPages() }

    if (pages.isEmpty()) return

    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var details by remember { mutableStateOf<MessageSourcePage?>(null) }
    val external = LocalUriHandler.current
    val openSource: (MessageSourcePage) -> Unit = { source ->
        if (WebSourceLinkPolicy.allows(source.url)) {
            runCatching { if (onOpenLink != null) onOpenLink(source.url) else external.openUri(source.url) }
        }
    }

    AssistChip(
        onClick = { sheetOpen = true },
        label = { Text(stringResource(R.string.gaia_ui_sources_count, pages.size)) },
        leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = Modifier.sizeIn(minHeight = 48.dp).testTag("web-sources-shortcut"),
    )

    if (sheetOpen) {
        val imageLoader = rememberSourceIconImageLoader()

        ModalBottomSheet(
            onDismissRequest = {
                sheetOpen = false
                details = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            modifier = Modifier.testTag("web-sources-sheet"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.gaia_ui_sources),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                GaiaIconButton(stringResource(R.string.gaia_ui_close_sources), Icons.Outlined.Close, {
                    sheetOpen = false
                    details = null
                })
            }
            SourceList(pages, imageLoader, showDetails = { details = it }, open = openSource)
        }
    }

    details?.takeIf { sheetOpen }?.let { source ->
        SourceDetails(source, open = { openSource(source) }) { details = null }
    }
}

@Composable
private fun SourceList(
    pages: List<MessageSourcePage>,
    imageLoader: ImageLoader,
    showDetails: (MessageSourcePage) -> Unit,
    open: (MessageSourcePage) -> Unit,
) {
    LazyColumn {
        for (cited in listOf(true, false)) {
            val group = pages.filter { it.citedInAnswer == cited }

            if (group.isNotEmpty()) {
                item(key = "sources-heading-$cited") {
                    Text(
                        stringResource(if (cited) R.string.gaia_ui_source_cited else R.string.gaia_ui_source_other),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { heading() },
                    )
                }
                items(group, key = { source -> source.url }) { source ->
                    SourceRow(source, imageLoader, showDetails = { showDetails(source) }) { open(source) }
                }
            }
        }
    }
}

@Composable
private fun SourceDetails(
    source: MessageSourcePage,
    open: () -> Unit,
    dismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.gaia_ui_source_details)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(source.title.sourceLabel())
                Text(
                    source.url.sourceLabel(),
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 48.dp)
                            .clickable(
                                enabled = WebSourceLinkPolicy.allows(source.url),
                                role = Role.Button,
                                onClickLabel = stringResource(R.string.gaia_ui_open_source),
                                onClick = open,
                            ).padding(vertical = 8.dp),
                )
                if (source.observedAt.isNotBlank()) {
                    Text(stringResource(R.string.gaia_ui_source_retrieved, source.observedAt.sourceLabel()))
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.gaia_ui_source_close)) } },
    )
}

@Composable
private fun SourceRow(
    source: MessageSourcePage,
    imageLoader: ImageLoader,
    showDetails: () -> Unit,
    open: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .clickable(
                        enabled = WebSourceLinkPolicy.allows(source.url),
                        role = Role.Button,
                        onClick = open,
                    ).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SourceIcon(source.faviconUrl, imageLoader)

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    source.title.sourceLabel(),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    source.domain.sourceLabel(),
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(if (source.opened) R.string.gaia_ui_source_opened else R.string.gaia_ui_source_search_result),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        GaiaIconButton(stringResource(R.string.gaia_ui_source_details_for, source.title.sourceLabel()), Icons.Outlined.Info, showDetails)
    }
}

private fun String.sourceLabel(): String =
    map {
        if (it.isISOControl() ||
            it in '\u202a'..'\u202e' ||
            it in '\u2066'..'\u2069'
        ) {
            ' '
        } else {
            it
        }
    }.joinToString("")
