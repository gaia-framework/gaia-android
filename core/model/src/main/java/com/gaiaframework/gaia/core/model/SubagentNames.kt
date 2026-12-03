package com.gaiaframework.gaia.core.model

/** Match the server's ECMAScript String.trim before validating or identifying a spawn. */
fun normalizeSubagentName(name: String): String = name.trim { it in NAME_EDGE_WHITESPACE }

private val NAME_EDGE_WHITESPACE =
    setOf(
        '\u0009',
        '\u000A',
        '\u000B',
        '\u000C',
        '\u000D',
        '\u0020',
        '\u00A0',
        '\u1680',
        '\u2028',
        '\u2029',
        '\u202F',
        '\u205F',
        '\u3000',
        '\uFEFF',
    ) + ('\u2000'..'\u200A')
