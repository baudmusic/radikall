package com.radiko.text

import platform.Foundation.NSString
import platform.Foundation.precomposedStringWithCompatibilityMapping

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun String.nfkc(): String = (this as NSString).precomposedStringWithCompatibilityMapping
