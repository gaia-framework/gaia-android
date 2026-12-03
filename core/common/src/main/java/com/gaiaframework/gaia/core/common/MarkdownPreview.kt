package com.gaiaframework.gaia.core.common

import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.Node
import org.commonmark.parser.Parser
import org.commonmark.renderer.NodeRenderer
import org.commonmark.renderer.text.LineBreakRendering
import org.commonmark.renderer.text.TextContentNodeRendererContext
import org.commonmark.renderer.text.TextContentRenderer

/** A presentation-only projection; never replace the source used for copying or storage. */
object MarkdownPreview {
    private val extensions = listOf(TablesExtension.create())
    private val parser = Parser.builder().extensions(extensions).build()
    private val renderer =
        TextContentRenderer
            .builder()
            .lineBreakRendering(LineBreakRendering.SEPARATE_BLOCKS)
            .nodeRendererFactory(::TablePreviewCells)
            .extensions(extensions)
            .build()

    fun text(markdown: String): String = renderer.render(parser.parse(markdown)).trim()
}

/** Use readable column separators without rewriting literal pipes inside cell content. */
private class TablePreviewCells(
    private val context: TextContentNodeRendererContext,
) : NodeRenderer {
    override fun getNodeTypes(): Set<Class<out Node>> = setOf(TableCell::class.java)

    override fun render(node: Node) {
        var child = node.firstChild
        while (child != null) {
            context.render(child)
            child = child.next
        }
        if (node.next != null) context.writer.write(" · ")
    }
}
