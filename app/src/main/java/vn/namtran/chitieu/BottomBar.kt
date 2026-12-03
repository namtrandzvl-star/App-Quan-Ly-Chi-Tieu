package vn.namtran.chitieu

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val RailSidePadding = 8.dp
private val RailHeight = 65.dp
private val DiscCenter = 22.dp
private val IdleIconCenter = 40.dp
private const val RAIL_MOTION_MS = 410
private const val ICON_RISE_DELAY_MS = 120

@Composable
internal fun BottomBar(active: Destination, select: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tabs = Destination.entries
    val lane = animateFloatAsState(
        targetValue = active.ordinal.toFloat(),
        animationSpec = tween(RAIL_MOTION_MS, easing = SettleEasing),
        label = "Sliding tab notch"
    )
    val transition = updateTransition(active, label = "Active tab lift")
    val rail = remember { Path() }
    val film = remember(colors.surface, colors.surfaceVariant) {
        Brush.verticalGradient(listOf(colors.surface, colors.surfaceVariant))
    }

    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.widthIn(max = 276.dp).fillMaxWidth().height(RailHeight)) {
            Canvas(Modifier.matchParentSize()) {
                val side = RailSidePadding.toPx()
                val slot = (size.width - 2 * side) / tabs.size
                val index = if (layoutDirection == LayoutDirection.Rtl) tabs.lastIndex - lane.value else lane.value
                val centerX = side + slot * (index + .5f)
                val railTop = 18.dp.toPx()
                val railBottom = size.height - 3.dp.toPx()
                val corner = 11.dp.toPx()
                val half = minOf(31.dp.toPx(), slot * .51f)
                val left = maxOf(corner, centerX - half)
                val right = minOf(size.width - corner, centerX + half)
                val depth = 31.dp.toPx()

                // The shoulders meet the straight rail tangentially, and the center of the notch follows the disc.
                rail.rewind()
                rail.moveTo(0f, railTop + corner)
                rail.quadraticTo(0f, railTop, corner, railTop)
                rail.lineTo(left, railTop)
                rail.cubicTo(left + half * .26f, railTop, centerX - half * .92f, railTop + depth, centerX, railTop + depth)
                rail.cubicTo(centerX + half * .92f, railTop + depth, right - half * .26f, railTop, right, railTop)
                rail.lineTo(size.width - corner, railTop)
                rail.quadraticTo(size.width, railTop, size.width, railTop + corner)
                rail.lineTo(size.width, railBottom - corner)
                rail.quadraticTo(size.width, railBottom, size.width - corner, railBottom)
                rail.lineTo(corner, railBottom)
                rail.quadraticTo(0f, railBottom, 0f, railBottom - corner)
                rail.close()

                translate(top = 2.dp.toPx()) { drawPath(rail, colors.scrim.copy(alpha = .13f)) }
                drawPath(rail, film)
                drawPath(rail, colors.outline.copy(alpha = .3f), style = Stroke(.7.dp.toPx()))

                val discCenter = Offset(centerX, DiscCenter.toPx())
                val radius = minOf(19.dp.toPx(), half * .67f)
                drawCircle(colors.scrim.copy(alpha = .13f), radius, discCenter + Offset(0f, 2.dp.toPx()))
                drawCircle(colors.secondaryContainer, radius, discCenter)
                drawCircle(colors.outline.copy(alpha = .28f), radius, discCenter, style = Stroke(.7.dp.toPx()))
            }

            Row(
                Modifier.matchParentSize().selectableGroup().padding(horizontal = RailSidePadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { destination ->
                    val selected = active == destination
                    val interactions = remember { MutableInteractionSource() }
                    val pressed by interactions.collectIsPressedAsState()
                    val lift = transition.animateFloat(
                        transitionSpec = {
                            if (targetState == destination) {
                                tween(260, delayMillis = ICON_RISE_DELAY_MS, easing = SettleEasing)
                            } else {
                                tween(150, easing = SettleEasing)
                            }
                        },
                        label = "Tab lift ${destination.name}"
                    ) { if (it == destination) 1f else 0f }
                    val pressScale = animateFloatAsState(
                        targetValue = if (pressed) .9f else 1f,
                        animationSpec = tween(TOUCH_MS),
                        label = "Tab press ${destination.name}"
                    )
                    Box(
                        Modifier.weight(1f).fillMaxHeight().selectable(
                            selected = selected, interactionSource = interactions, indication = null,
                            role = Role.Tab, onClick = { select(destination) }
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            destination.icon, destination.title,
                            Modifier.size(21.dp).graphicsLayer {
                                val raised = lift.value
                                val mid = (IdleIconCenter - RailHeight / 2).toPx()
                                translationY = mid + (DiscCenter - IdleIconCenter).toPx() * raised
                                scaleX = (1f + raised * .24f) * pressScale.value
                                scaleY = scaleX
                            },
                            tint = if (selected) colors.primary else colors.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
