package com.gatar.recipedealer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gatar.recipedealer.R

/**
 * Marks a thumbnail that is the server's AI sketch of the dish (`thumbnailKind = generated`), not a photo of the
 * recipe: a small, semi-transparent "✦ AI" in the bottom-right corner, the same in every language; a long press (or
 * a tap) shows the explanation, which is also what a screen reader says. Drawn by the app, never in the image.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.AiChip(compact: Boolean = false) {
    val label = stringResource(R.string.ai_illustration)
    // TooltipBox does not pass its modifier's alignment to the parent Box: align a wrapper instead.
    Box(Modifier.align(Alignment.BottomEnd).padding(if (compact) 3.dp else 6.dp)) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Row(
            Modifier
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp)
                .clearAndSetSemantics { contentDescription = label },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.AutoAwesome, null, Modifier.size(if (compact) 9.dp else 12.dp),
                tint = Color.White.copy(alpha = 0.9f))
            Text("AI", color = Color.White.copy(alpha = 0.9f), fontSize = if (compact) 8.sp else 10.sp,
                lineHeight = if (compact) 9.sp else 12.sp)
        }
    }
    }
}
