package com.focusproof.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.focusproof.app.session.Goal
import com.focusproof.app.ui.OrbColors

/**
 * F3 goals: a checkbox list. Ticking a goal is one-way — it sends `goal_done`
 * to the laptop and strikes the text through.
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        goals.forEachIndexed { index, goal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = goal.done,
                        enabled = !goal.done,
                        onValueChange = { checked -> if (checked) onGoalDone(index) },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (goal.done) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Goal completed",
                        tint = OrbColors.Focused,
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Checkbox(checked = false, onCheckedChange = { onGoalDone(index) })
                }
                Text(
                    text = goal.text,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (goal.done) TextDecoration.LineThrough else null,
                    color = if (goal.done) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}
