package com.radiko.platform

expect fun openUrl(url: String)

/** 装了那个 App 就用 [app] 打开（`orpheus://song/…`），没装、打不开时用网页 [web]。 */
expect fun openAppUrl(app: String?, web: String)
