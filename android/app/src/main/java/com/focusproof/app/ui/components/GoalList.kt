package com.focusproof.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.Goal
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type

/**
 * F3 goals: a compact checklist. Tapping toggles a goal: ticking sends
 * `goal_done` to the laptop, tapping again un-ticks it so a mis-tap is fixable.
 */
@Composable
fun GoalList(
    goals: List<Goal>,
    onGoalDone: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (goals.isEmpty()) {
        Text(
            text = "No goals set. Add them before you start.",
            style = Type.Subtle,
            modifier = modifier,
        )
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, RoundedCornerShape(Radius.card))
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("TODAY'S GOALS", style = Type.Label, modifier = Modifier.padding(bottom = 4.dp))
        goals.forEachIndexed { index, goal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.sm))
                    .clickable(enabled = !goal.done) { onGoalDone(index) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                val ring by animateColorAsState(
                    if (goal.done) AppColors.Success else AppColors.Border,
                    tween(300),
                    label = "goalRing",
                )
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, ring, CircleShape)
                        .background(if (goal.done) AppColors.SuccessSoft else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    if (goal.done) {
                        Text("✓", color = AppColors.Success, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Text(
                    text = goal.text,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (goal.done) TextDecoration.LineThrough else null,
                    color = if (goal.done) AppColors.Muted else AppColors.OnBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
