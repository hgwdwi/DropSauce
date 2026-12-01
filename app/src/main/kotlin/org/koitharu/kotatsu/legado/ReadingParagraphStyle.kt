package org.koitharu.kotatsu.legado

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.em

internal fun visuallyIndented(text: String, indent: Int, startsParagraph: Boolean = true): AnnotatedString {
    val amount = ReadingParagraphs.normalizeIndent(indent)
    if (amount == 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val style = ParagraphStyle(textIndent = TextIndent(firstLine = amount.em))
        ReadingParagraphs.indentRanges(text, startsParagraph).forEach {
            addStyle(style, it.first, it.last + 1)
        }
    }
}

/** Apply the same maximum-width policy after horizontal margins in both reading surfaces. */
internal fun Modifier.readingColumnWidth(value: Int): Modifier {
    val width = ReadingParagraphs.normalizeWidth(value)
    return if (width == 0) this else widthIn(max = width.dp)
}
