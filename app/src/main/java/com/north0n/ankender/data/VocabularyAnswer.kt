package com.north0n.ankender.data

import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.englishTerms

// Only the reverse answer loads this CSS. The same field still reads as plain
// comma-separated English on the forward card and in Anki's duplicate checks.
internal const val REVERSE_ANSWER = """{{FrontSide}}<hr><style>
.ak-term { display: block; margin: .55em 0; }
.ak-sep { display: none; }
.ak-term[data-ipa]::after {
  content: "[" attr(data-ipa) "]";
  display: inline-block;
  max-width: 100%;
  margin-left: .45em;
  overflow-wrap: anywhere;
  font-size: .92em;
  opacity: .74;
}
</style>{{Expression}}"""

internal fun CardDraft.englishField(encode: (String) -> String): String =
    englishTerms().joinToString("""<span class="ak-sep">, </span>""") { term ->
        val ipa = pronunciations.getValue(term)
        """<span class="ak-term" data-ipa="${encode(ipa)}">${encode(term)}</span>"""
    }
