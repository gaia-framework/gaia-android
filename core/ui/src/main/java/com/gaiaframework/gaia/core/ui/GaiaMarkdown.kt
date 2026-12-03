package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import com.gaiaframework.gaia.core.common.MarkdownPreview
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState

/** A message may consume a known app link before the external web-link policy is applied. */
val LocalMarkdownAppLink = staticCompositionLocalOf<(String) -> Boolean> { { false } }

/** Native, selectable Markdown. Images remain on the existing structured media path. */
@Composable
fun GaiaMarkdown(
    content: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val appLink = LocalMarkdownAppLink.current
    val external = LocalUriHandler.current
    val links =
        remember(external, onOpenLink, appLink) {
            object : UriHandler {
                override fun openUri(uri: String) {
                    if (appLink(uri)) return
                    if (MarkdownLinkPolicy.allows(uri)) {
                        runCatching { if (onOpenLink != null) onOpenLink(uri) else external.openUri(uri) }
                    }
                }
            }
        }
    val state = rememberMarkdownState(content, retainState = true)
    CompositionLocalProvider(LocalUriHandler provides links) {
        SelectionContainer {
            Markdown(
                markdownState = state,
                components =
                    markdownComponents(table = { model ->
                        MarkdownTable(
                            model.content,
                            model.node,
                            model.typography.table,
                            headerBlock = {
                                text,
                                header,
                                width,
                                style,
                                ->
                                MarkdownTableHeader(text, header, width, style, maxLines = Int.MAX_VALUE)
                            },
                            rowBlock = { text, row, width, style -> MarkdownTableRow(text, row, width, style, maxLines = Int.MAX_VALUE) },
                        )
                    }),
                modifier = modifier.fillMaxWidth(),
                colors =
                    markdownColor(
                        text = LocalContentColor.current,
                        codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                typography =
                    markdownTypography(
                        h1 = MaterialTheme.typography.headlineSmall,
                        h2 = MaterialTheme.typography.titleLarge,
                        h3 = MaterialTheme.typography.titleMedium,
                        h4 = MaterialTheme.typography.titleMedium,
                        h5 = MaterialTheme.typography.titleSmall,
                        h6 = MaterialTheme.typography.labelLarge,
                        text = style,
                        paragraph = style,
                        ordered = style,
                        bullet = style,
                        list = style,
                        textLink =
                            TextLinkStyles(
                                SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
                            ),
                    ),
                error = { Text(remember(content) { MarkdownPreview.text(content) }, style = style) },
            )
        }
    }
}
