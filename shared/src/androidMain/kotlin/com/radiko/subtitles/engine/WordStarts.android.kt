package com.radiko.subtitles.engine

import java.text.BreakIterator
import java.util.Locale

internal actual fun systemWordStarts(text: String): Set<Int>? {
    val words = BreakIterator.getWordInstance(Locale.JAPANESE)
    words.setText(text)
    return buildSet {
        var at = words.first()
        while (at != BreakIterator.DONE) {
            add(at)
            at = words.next()
        }
    }
}
