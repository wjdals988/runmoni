package com.runmoni.app.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrainingSheet(title: String, dismiss: () -> Unit, footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit) {
    FittingSheet(title, dismiss, {}, footer, content=content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FittingSheet(title: String, dismiss: () -> Unit, preview: @Composable ColumnScope.() -> Unit,
    footer: @Composable ColumnScope.() -> Unit, page:Int=0, content: @Composable ColumnScope.() -> Unit) {
    var generation by remember { mutableIntStateOf(0) }
    val sheet = key(generation) { rememberModalBottomSheetState(skipPartiallyExpanded = true) }
    ModalBottomSheet(onDismissRequest = {
        dismiss()
        // A nested edit can consume dismissal while the dialog is already hidden.
        if (!sheet.isVisible) generation++
    }, sheetState = sheet,
        containerColor = RunmoniColors.Paper, contentColor = RunmoniColors.Ink,
        dragHandle = { BottomSheetDefaults.DragHandle(Modifier.padding(top = 2.dp)) }) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = pageGutter()).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "닫기") }
            }
            val pinned = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 540 &&
                androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.5f
            if (pinned) preview()
            key(title, page) { Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (!pinned) preview()
                content()
            } }
            Spacer(Modifier.height(8.dp))
            footer()
        }
    }
}

@Composable
internal fun ValueRow(label: String, value: String, tag: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action)
        .heightIn(min = 48.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val style = MaterialTheme.typography.titleSmall
        val measure = androidx.compose.ui.text.rememberTextMeasurer()
        BoxWithConstraints(Modifier.weight(1f).padding(vertical = 8.dp)) {
            val required = remember(label, value, style, measure) {
                measure.measure(label, style, softWrap = false).size.width +
                    measure.measure(value, style, softWrap = false).size.width
            }
            if (required + with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.roundToPx() } <= constraints.maxWidth) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, Modifier.alignByBaseline(), style = style)
                    Text(value, Modifier.alignByBaseline(), style = style, color = RunmoniColors.Muted)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, style = style)
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                }
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = RunmoniColors.Muted)
    }
    HorizontalDivider(color = RunmoniColors.Line)
}

@Composable
internal fun NumberEntry(label: String, value: String, unit: String, valid: Boolean, tag: String, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val ink = RunmoniColors.Ink
    val decimal = tag in listOf("goal_value","turn_value") && unit == "km"
    val maxLength = if (tag == "weekly_minutes" || tag == "annual_goal") 4 else 3
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, { input ->
            val normalized = if (decimal) input.replace(',', '.') else input
            val allowed = if (decimal) normalized.matches(Regex("[0-9]{0,3}([.][0-9]{0,3})?"))
                else normalized.length <= maxLength && normalized.all { it in '0'..'9' }
            if (allowed) change(normalized)
        },
            Modifier.widthIn(min = 62.dp, max = 208.dp).width(IntrinsicSize.Min).heightIn(min = 64.dp)
                .testTag(tag).semantics { contentDescription = label; if (!valid) error("범위를 확인해 주세요") },
            singleLine = true, cursorBrush = SolidColor(ink),
            textStyle = MaterialTheme.typography.displayLarge.copy(color = ink, fontWeight = FontWeight.Bold,
                fontSize = if (decimal && value.length > 5) 40.sp else 56.sp, textAlign = TextAlign.Center, fontFeatureSettings = "tnum"),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        Text(unit, style = MaterialTheme.typography.titleLarge, color = RunmoniColors.Muted)
    }
}

@Composable
internal fun InlineChoice(label: String, selected: Boolean, tag: String, enabled: Boolean = true, choose: () -> Unit) {
    Box(Modifier.selectable(selected, enabled, Role.RadioButton, choose).testTag(tag)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected && enabled) RunmoniColors.Ink else RunmoniColors.Muted)
        if (selected) Spacer(Modifier.align(Alignment.BottomCenter).size(24.dp, 2.dp).background(RunmoniColors.Primary))
    }
}
