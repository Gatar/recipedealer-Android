package com.gatar.recipedealer.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.toSize

/**
 * The size of the window this composable runs in, in dp (in place of `Configuration.screenWidthDp` /
 * `screenHeightDp`, which lint flags). Inside a `Dialog` it is the dialog's own window: read it outside.
 */
@Composable
fun windowSizeDp(): DpSize = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
