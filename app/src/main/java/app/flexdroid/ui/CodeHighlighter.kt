package app.flexdroid.ui

import android.graphics.Color
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.widget.EditText

/** Colours Java keywords, strings, numbers and comments while the user types. */
object CodeHighlighter {

    private val KEYWORDS = listOf(
        "if", "else", "for", "while", "do", "return", "new", "null", "true", "false", "try", "catch",
        "finally", "throw", "break", "continue", "switch", "case", "default", "instanceof", "import",
        "int", "long", "boolean", "float", "double", "char", "byte", "short", "void", "this",
        "global", "self", "args", "hook"
    )

    // One pass over the text; the first group that matched decides the colour.
    private val TOKEN = Regex(
        "(//[^\\n]*|/\\*[\\s\\S]*?\\*/)" +
            "|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')" +
            "|\\b(" + KEYWORDS.joinToString("|") + ")\\b" +
            "|\\b(\\d+(?:\\.\\d+)?[fFlLdD]?)\\b"
    )

    private val COMMENT = Color.parseColor("#8A93A5")
    private val STRING = Color.parseColor("#3DAE6B")
    private val KEYWORD = Color.parseColor("#C06BE0")
    private val NUMBER = Color.parseColor("#E08A3C")

    fun attach(input: EditText) {
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (s != null) apply(s)
            }
        })
        apply(input.text)
    }

    private fun apply(text: Editable) {
        for (span in text.getSpans(0, text.length, ForegroundColorSpan::class.java)) text.removeSpan(span)
        for (match in TOKEN.findAll(text)) {
            val color = when {
                match.groups[1] != null -> COMMENT
                match.groups[2] != null -> STRING
                match.groups[3] != null -> KEYWORD
                else -> NUMBER
            }
            text.setSpan(
                ForegroundColorSpan(color),
                match.range.first,
                match.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
