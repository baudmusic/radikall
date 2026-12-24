package com.radiko.text

/** Unicode NFKC：全角半角、半角片假名、㈱ 这类写法统一成一种，比较文字时用。 */
internal expect fun String.nfkc(): String
