@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.example.todowallapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing

/** The one snackbar host, so any screen can offer Undo. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/** Text colours of the six name-picked colours, for light theme (dark, saturated tones). */
private val ListDotLight = listOf(
    Color(0xFF7A2614), // coral
    Color(0xFF6B3F00), // apricot
    Color(0xFF2F4A23), // sage
    Color(0xFF1F4A46), // teal
    Color(0xFF43386B), // lavender
    Color(0xFF6E2944), // rose
)

/** The same six colours for dark theme (pale tones). */
private val ListDotDark = listOf(
    Color(0xFFFFDBD0),
    Color(0xFFFFE0B8),
    Color(0xFFDCEBD3),
    Color(0xFFCDE8E5),
    Color(0xFFE6DEF5),
    Color(0xFFF8D9E3),
)

/**
 * A small filled circle in one of six colours picked from the name, so the same list is the same colour everywhere.
 * Follows the app's own theme setting, not the system's. Decorative: the name always sits beside it.
 */
@Composable
fun ListDot(name: String, size: Dp = 10.dp) {
    val palette = if (LocalWallColors.current.isDark) ListDotDark else ListDotLight
    val color = palette[Math.abs(name.lowercase().hashCode().toLong()).rem(palette.size).toInt()]
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .clearAndSetSemantics { },
    )
}

/** A small rounded label, like "Due" or "Soon". */
@Composable
fun Pill(text: String, container: Color = MaterialTheme.colorScheme.tertiaryContainer, content: Color = MaterialTheme.colorScheme.onTertiaryContainer) {
    Surface(shape = RoundedCornerShape(50), color = container) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs),
        )
    }
}

/** Which colour role an [AppCard] uses. Screens pick a kind, never a colour. */
enum class CardKind {
    /** An ordinary card. */
    Plain,
    /** Something that needs a look: a problem or a clash. */
    Notice,
    /** The setup card only. */
    Accent,
}

/** The one card for the whole app: full width, 16 dp inside, 8 dp between neighbours, no shadow. Tappable when [onClick] is given. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    kind: CardKind = CardKind.Plain,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val colors = CardDefaults.cardColors(
        containerColor = when (kind) {
            CardKind.Plain -> cs.surfaceContainerLow
            CardKind.Notice -> cs.tertiaryContainer
            CardKind.Accent -> cs.secondaryContainer
        },
    )
    val outer = modifier.fillMaxWidth().padding(vertical = Spacing.cardGap / 2)
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(Spacing.l), content = content)
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = outer, shape = MaterialTheme.shapes.large, colors = colors, elevation = CardDefaults.cardElevation(0.dp), content = inner)
    } else {
        Card(modifier = outer, shape = MaterialTheme.shapes.large, colors = colors, elevation = CardDefaults.cardElevation(0.dp), content = inner)
    }
}

/** A heading above a group of cards or rows: sentence case, with an optional count and a trailing action. Starts at the screen's own edge, so the caller supplies the 16 dp gutter. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, count: Int? = null, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                append(text)
                if (count != null) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(" · $count") }
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (action != null) action()
    }
}

/** The big title at the top of a tab, with an optional line under it and an optional trailing action. The caller supplies the gutter. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, action: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.l, bottom = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (action != null) action()
    }
}

/** An inset white group with rounded corners: put rows inside, with [GroupDivider] between them. Includes the 16 dp gutter. */
@Composable
fun Grouped(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.gutter).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLow),
        content = content,
    )
}

/** The thin line between rows in a group, starting past the avatar. */
@Composable
fun GroupDivider(inset: Dp = 66.dp) {
    Box(Modifier.fillMaxWidth().padding(start = inset).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

/** The shape of row [index] of [count] in a group made of separate list items: only the first and last are rounded. */
@Composable
fun groupRowShape(index: Int, count: Int): Shape {
    val r = MaterialTheme.shapes.medium.topStart
    val none = CornerSize(0.dp)
    val top = index == 0
    val bottom = index == count - 1
    return RoundedCornerShape(
        topStart = if (top) r else none, topEnd = if (top) r else none,
        bottomStart = if (bottom) r else none, bottomEnd = if (bottom) r else none,
    )
}

/**
 * One row of a group inside a LazyColumn: the 16 dp gutter, the group's rounded ends on the first and last row,
 * and a divider under every row but the last. Use 72 dp for rows with a 40 dp avatar and 16 dp for rows without.
 */
@Composable
fun GroupedRow(index: Int, count: Int, dividerInset: Dp = 72.dp, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)
            .clip(groupRowShape(index, count)).background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        content()
        if (index < count - 1) GroupDivider(dividerInset)
    }
}

/** A centred "nothing here" message with a large icon, a title and a line of explanation. */
@Composable
fun EmptyState(title: String, body: String, icon: ImageVector? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xxl * 1.5f, horizontal = Spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** An end-aligned row of text buttons for a card's low-stakes actions, so they never look oddly indented. */
@Composable
fun QuietActions(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    FlowRow(
        modifier.fillMaxWidth().padding(top = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
    ) {
        content()
    }
}

/** A 20 dp icon with a line of text beside it, top-aligned, for a fact such as an address or a note. */
@Composable
fun IconLine(
    icon: ImageVector,
    text: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String? = null,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.m))
        Text(text, style = style, modifier = Modifier.weight(1f))
    }
}

/** A heading row with a one-line summary that opens and closes the content under it. Remembers its state across rotation. */
@Composable
fun CollapsibleSection(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    startOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (summary != null) {
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Show less" else "Show more",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) content()
    }
}

/** A dialog with one text field, a Cancel text button and a Save button that stays off while the field is blank. */
@Composable
fun TextEntryDialog(
    title: String,
    label: String,
    initial: String = "",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(enabled = value.isNotBlank(), onClick = { onSave(value.trim()) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A yes/no dialog with a Cancel text button. When [destructive], the confirm button is red. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * A pick-one control: a row of chips that wraps; the chosen one is filled. No check mark, so a chip keeps
 * its width when picked and its neighbours do not shift. Keeps radio-button semantics for screen readers.
 */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(i) },
                label = { Text(label, maxLines = 1) },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

/** One entry of [CardMenu]. A [destructive] entry is drawn in the error colour. */
internal class MenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * A ⋮ button and its menu, on a surface that stands clear of the page in both themes. [open]
 * is held by the caller, so something else (a long press on the row) can open the same menu.
 */
@Composable
internal fun CardMenu(open: Boolean, onOpenChange: (Boolean) -> Unit, actions: List<MenuAction>) {
    val scheme = MaterialTheme.colorScheme
    Box {
        IconButton(onClick = { onOpenChange(true) }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = scheme.onSurfaceVariant)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { onOpenChange(false) },
            containerColor = scheme.surfaceContainerHigh,
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = action.icon?.let { icon -> { Icon(icon, contentDescription = null) } },
                    colors = if (action.destructive) {
                        MenuDefaults.itemColors(textColor = scheme.error, leadingIconColor = scheme.error)
                    } else {
                        MenuDefaults.itemColors()
                    },
                    onClick = {
                        onOpenChange(false)
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** An icon sized and spaced to sit at the start of a button's label. Decorative. */
@Composable
internal fun ButtonIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
}
