package com.radiko.text

internal actual fun String.nfkc(): String = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFKC)
