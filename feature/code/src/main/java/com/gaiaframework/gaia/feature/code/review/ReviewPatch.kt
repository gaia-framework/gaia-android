package com.gaiaframework.gaia.feature.code.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.patches
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel

@Composable private fun PatchView(patch: FilePatch) {
    var expanded by remember(patch.header) { mutableStateOf(true) }
    val file = patch.file
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded)"Fold file" else "Expand file")
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                file?.previous?.let { Text("From $it", style = MaterialTheme.typography.bodySmall) }
                Text(
                    patch.header,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            file?.let { Text(it.status, style = MaterialTheme.typography.labelMedium) }
        }
        if (expanded) PatchBody(patch)
    }
}

private fun additionColor(surface: Color): Color = if (surface.luminance() < 0.4f) Color(0xFF91E8B4) else Color(0xFF006835)

@Composable private fun PatchBody(patch: FilePatch) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider()
    if (patch.lines.isEmpty()) Text("No patch text available.", Modifier.padding(12.dp))
    val type = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val added = additionColor(colors.surface)
    val removed = colors.error
    val lines =
        remember(patch, colors, type) {
            androidx.compose.ui.text.buildAnnotatedString {
                patch.lines.forEachIndexed { index, row ->
                    if (index != 0) append('\n')
                    val color =
                        when {
                            row.new != null && row.old == null -> added
                            row.old != null && row.new == null -> removed
                            else -> colors.onSurface
                        }
                    pushStyle(
                        androidx.compose.ui.text
                            .SpanStyle(
                                color = color,
                                background = if (color == colors.onSurface) Color.Transparent else color.copy(alpha = 0.12f),
                            ),
                    )
                    append(row.text.replace("\t", "    "))
                    pop()
                }
            }
        }
    PatchLines(patch, lines)
}

@Composable private fun PatchLines(
    patch: FilePatch,
    lines: androidx.compose.ui.text.AnnotatedString,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (patch.lines.isNotEmpty()) {
            val gutters = remember(patch) { patch.gutters() }
            gutters.forEachIndexed { index, gutter ->
                val shade = if (index == 0) colors.surfaceContainerHigh else colors.surfaceContainer
                Text(
                    gutter,
                    Modifier.background(shade).padding(horizontal = 6.dp),
                    style = type,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    softWrap = false,
                )
            }
            SelectionContainer(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                Text(lines, Modifier.padding(horizontal = 6.dp), style = type, softWrap = false)
            }
        }
    }
}

@Composable internal fun ReviewSelector(
    state: CodeState,
    model: CodeViewModel,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ReviewScope.entries.forEach { scope ->
            FilterChip(state.scope == scope, { model.scope(scope) }, label = { Text(scope.title) }, enabled = state.canScope)
        }
    }
}

@Composable internal fun ReviewPatch(review: CodeReview) {
    val changes = remember(review) { review.patches().map { it.copy(lines = it.displayLines()) } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        changes.forEach { patch -> PatchView(patch) }
    }
}
