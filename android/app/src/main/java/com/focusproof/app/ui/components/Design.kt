package com.focusproof.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusproof.app.ui.AppColors
import com.focusproof.app.ui.Radius
import com.focusproof.app.ui.Spacing
import com.focusproof.app.ui.Type

/**
 * Reusable building blocks for the FocusProof design system (0.3).
 *
 * Every screen is composed from these so spacing, radii and colours stay
 * consistent: near-black canvas, elevated cards with a 1dp hairline border,
 * one accent per screen, no heavy shadows.
 */

/**
 * Elevated card: 22dp corners, 1dp hairline border, no shadow.
 * [title] renders the small uppercase letter-spaced section label.
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, RoundedCornerShape(Radius.card))
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (title != null || trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (title != null) Text(title.uppercase(), style = Type.Label)
                    if (subtitle != null) {
                        Text(subtitle, style = Type.Subtle, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                trailing?.invoke()
            }
        }
        content()
    }
}

enum class StatusTone { Positive, Warning, Negative, Neutral, Accent }

/** Small rounded status chip: a dot + short label, tinted by [tone]. */
@Composable
fun StatusPill(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val color = when (tone) {
        StatusTone.Positive -> AppColors.Success
        StatusTone.Warning -> AppColors.Warning
        StatusTone.Negative -> AppColors.Danger
        StatusTone.Neutral -> AppColors.Muted
        StatusTone.Accent -> AppColors.Accent
    }
    val animated by animateColorAsState(color, tween(400), label = "pillColor")
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(animated.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(animated))
        Text(text, style = Type.Label.copy(fontSize = 11.sp, letterSpacing = 0.4.sp), color = animated, maxLines = 1)
    }
}

/**
 * Pill-shaped button used for actions. Selection is shown with a soft accent
 * wash and a tinted border — no shadows.
 */
@Composable
fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    accent: Color = AppColors.Accent,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val container by animateColorAsState(
        if (selected) accent.copy(alpha = 0.18f) else AppColors.SurfaceHigh,
        tween(250),
        label = "pillBg",
    )
    val contentColor by animateColorAsState(
        when {
            !enabled -> AppColors.Muted.copy(alpha = 0.5f)
            selected -> accent
            else -> AppColors.OnBackground
        },
        tween(250),
        label = "pillFg",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(container)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.55f) else AppColors.Border,
                RoundedCornerShape(Radius.pill),
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (leading != null) leading() else if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Compact icon-over-label action tile used in the Session action row
 * (Park thought / Break / Music / Self-view). Equal width via [modifier].
 */
@Composable
fun ActionTile(
    label: String,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    accent: Color = AppColors.Accent,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val container by animateColorAsState(
        if (selected) accent.copy(alpha = 0.18f) else AppColors.SurfaceHigh,
        tween(250),
        label = "actionBg",
    )
    val contentColor by animateColorAsState(
        if (selected) accent else AppColors.OnBackground,
        tween(250),
        label = "actionFg",
    )
    Column(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(Radius.card))
            .background(container)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.5f) else AppColors.Border,
                RoundedCornerShape(Radius.card),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leading != null) leading() else if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        }
        Text(
            label,
            style = Type.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = contentColor,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

/** Small on/off chip (sound nudge, quiet mode, call pause…). Tap toggles. */
@Composable
fun ToggleChip(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color = AppColors.Accent,
    onCheckedChange: (Boolean) -> Unit,
) {
    val container by animateColorAsState(
        if (checked) accent.copy(alpha = 0.16f) else AppColors.Surface,
        tween(250),
        label = "toggleBg",
    )
    val contentColor by animateColorAsState(
        if (checked) accent else AppColors.Muted,
        tween(250),
        label = "toggleFg",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(container)
            .border(
                1.dp,
                if (checked) accent.copy(alpha = 0.45f) else AppColors.Border,
                RoundedCornerShape(Radius.pill),
            )
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(15.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Type.Label.copy(fontSize = 11.sp, letterSpacing = 0.5.sp), color = contentColor, maxLines = 1)
            Text(
                if (checked) "ON" else "OFF",
                style = Type.Label.copy(fontSize = 11.sp, letterSpacing = 0.5.sp, fontWeight = FontWeight.Bold),
                color = contentColor.copy(alpha = if (checked) 1f else 0.6f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Exclusive segmented options ([label] to value). The selected segment gets an
 * accent fill. Compact and overflow-safe on a 360dp phone.
 */
@Composable
fun <T> SegmentedChoice(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.pill))
            .background(AppColors.SurfaceHigh)
            .border(1.dp, AppColors.Border, RoundedCornerShape(Radius.pill))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                if (isSelected) AppColors.Accent else Color.Transparent,
                tween(250),
                label = "segBg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(bg)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) Color.White else AppColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Selectable card with an icon and a one-line description (work modes).
 * Three fit side by side on a 360dp phone.
 */
@Composable
fun ChoiceCard(
    title: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        if (selected) AppColors.AccentSoft else AppColors.SurfaceHigh,
        tween(250),
        label = "choiceBg",
    )
    val border by animateColorAsState(
        if (selected) AppColors.Accent else AppColors.Border,
        tween(250),
        label = "choiceBorder",
    )
    val iconTint by animateColorAsState(
        if (selected) AppColors.Accent else AppColors.Muted,
        tween(250),
        label = "choiceIcon",
    )
    Column(
        modifier = modifier
            .heightIn(min = 112.dp)
            .clip(RoundedCornerShape(Radius.card))
            .background(container)
            .border(if (selected) 1.5.dp else 1.dp, border, RoundedCornerShape(Radius.card))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = AppColors.OnBackground)
        Text(
            description,
            style = Type.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = AppColors.Muted,
            maxLines = 2,
            textAlign = TextAlign.Start,
        )
    }
}

/** Label + value stat used inside result cards. */
@Composable
fun StatBlock(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = AppColors.OnBackground,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineMedium, color = valueColor, maxLines = 1)
        Text(
            label.uppercase(),
            style = Type.Label.copy(fontSize = 10.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** A thin hairline divider matching the card border. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 1.dp).background(AppColors.Border))
}

/** Fixed-width spacer. */
@Composable
fun HSpacer(width: androidx.compose.ui.unit.Dp) = Spacer(Modifier.width(width))

/** Horizontal chip row that scrolls when it overflows a narrow phone. */
@Composable
fun ChipScroller(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * Expanding card used on Setup ("Permissions & features"): the header row
 * toggles its content, with a chevron that rotates smoothly.
 */
@Composable
fun CollapsibleCard(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
    trailingHeader: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(300), label = "chevron")
    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = AppColors.OnBackground)
                if (summary != null) {
                    Text(summary, style = Type.Subtle, modifier = Modifier.padding(top = 2.dp))
                }
            }
            trailingHeader?.invoke()
            Spacer(Modifier.width(Spacing.sm))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = AppColors.Muted,
                modifier = Modifier.size(22.dp).rotate(rotation),
            )
        }
        if (expanded) content()
    }
}

/** A big pill CTA with an accent fill; used as the single primary action per screen. */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (enabled) AppColors.Accent else AppColors.SurfaceHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) Color.White else AppColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
