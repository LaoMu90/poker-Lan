package com.example.poker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.poker.model.Card
import com.example.ui.theme.BrassGold
import com.example.ui.theme.CardBackDeep
import com.example.ui.theme.CardBlackSuit
import com.example.ui.theme.CardIvory
import com.example.ui.theme.CardRedSuit
import com.example.ui.theme.MonoChipFamily

@Composable
fun PlayingCardView(
    cardCode: String?,
    width: Dp = 54.dp,
    height: Dp = 76.dp,
    isHighlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    if (cardCode == null) {
        // Face-down luxury casino card back
        Surface(
            modifier = modifier.size(width = width, height = height),
            shape = shape,
            color = CardBackDeep,
            shadowElevation = 4.dp,
            border = BorderStroke(1.2.dp, BrassGold.copy(alpha = 0.7f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                val stroke = Stroke(width = 1.dp.toPx())
                drawRect(
                    color = BrassGold.copy(alpha = 0.45f),
                    style = stroke
                )
                val step = 7.dp.toPx()
                var x = 0f
                while (x < size.width) {
                    drawLine(
                        color = BrassGold.copy(alpha = 0.18f),
                        start = Offset(x, 0f),
                        end = Offset(0f, x),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    drawLine(
                        color = BrassGold.copy(alpha = 0.18f),
                        start = Offset(x, size.height),
                        end = Offset(size.width, x),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    x += step
                }
                drawCircle(
                    color = BrassGold.copy(alpha = 0.35f),
                    radius = size.minDimension * 0.22f,
                    style = stroke
                )
            }
        }
        return
    }

    val card = runCatching { Card.fromWireCode(cardCode) }.getOrNull() ?: return
    val suitColor = if (card.suit.isRed) CardRedSuit else CardBlackSuit
    val compact = width < 44.dp
    val cornerRankSize = if (compact) 11.sp else 14.sp
    val cornerSuitSize = if (compact) 10.sp else 12.sp
    val centerSuitSize = if (compact) 18.sp else 26.sp

    Surface(
        modifier = modifier.size(width = width, height = height),
        shape = shape,
        color = CardIvory,
        shadowElevation = if (isHighlighted) 8.dp else 4.dp,
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.dp,
            color = if (isHighlighted) BrassGold else Color(0xFFD6D0C4)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 3.dp else 5.dp, vertical = if (compact) 2.dp else 4.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((-3).dp)
            ) {
                Text(
                    text = card.rank.display,
                    color = suitColor,
                    fontFamily = MonoChipFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = cornerRankSize,
                    lineHeight = cornerRankSize
                )
                Text(
                    text = card.suit.symbol,
                    color = suitColor,
                    fontSize = cornerSuitSize,
                    lineHeight = cornerSuitSize
                )
            }

            Text(
                text = card.suit.symbol,
                color = suitColor,
                fontSize = centerSuitSize,
                modifier = Modifier.align(Alignment.Center)
            )

            if (!compact) {
                Text(
                    text = card.rank.display,
                    color = suitColor.copy(alpha = 0.85f),
                    fontFamily = MonoChipFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }
}

@Composable
fun EmptyCardSlot(
    width: Dp = 54.dp,
    height: Dp = 76.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.16f))
            .border(1.dp, Color.Transparent, RoundedCornerShape(8.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRoundRect(
                color = BrassGold.copy(alpha = 0.25f),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            )
        }
    }
}
