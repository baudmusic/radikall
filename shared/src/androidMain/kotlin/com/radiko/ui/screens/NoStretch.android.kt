package com.radiko.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal actual fun NoStretch(content: @Composable () -> Unit) = CompositionLocalProvider(LocalOverscrollConfiguration provides null, content = content)
