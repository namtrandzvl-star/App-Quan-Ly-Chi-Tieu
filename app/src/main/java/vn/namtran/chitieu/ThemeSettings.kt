package vn.namtran.chitieu

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ThemeSetting(hex: String?, select: (String?) -> Unit) {
    var quickPicker by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val preset = ThemeSwatch.entries.firstOrNull { it.hex == hex }
    val label = preset?.label ?: "#$hex"
    val color = preset?.color ?: themeSeed(requireNotNull(hex))
    val scheme = MaterialTheme.colorScheme
    Card {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Giao diện", style = MaterialTheme.typography.titleLarge)
                Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            Box {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outline)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { quickPicker = true },
                            modifier = Modifier.width(60.dp).semantics {
                                contentDescription = "Chọn nhanh màu giao diện. Màu hiện tại: $label"
                            }
                        ) {
                            Box(Modifier.size(width = 38.dp, height = 26.dp)
                                .background(color, RoundedCornerShape(7.dp))
                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(7.dp)))
                        }
                        VerticalDivider(Modifier.height(24.dp), color = scheme.outlineVariant)
                        IconButton(onClick = { details = true }) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Mở trình chỉnh màu")
                        }
                    }
                }
                DropdownMenu(expanded = quickPicker, onDismissRequest = { quickPicker = false }) {
                    Text(
                        "Màu giao diện",
                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Column(Modifier.padding(horizontal = 10.dp).selectableGroup()) {
                        ThemeSwatch.entries.chunked(5).forEach { row ->
                            Row {
                                row.forEach { swatch ->
                                    QuickSwatch(swatch, swatch.hex == hex) {
                                        select(swatch.hex)
                                        quickPicker = false
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 6.dp))
                    DropdownMenuItem(
                        text = { Text("Màu tùy chỉnh…") },
                        leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        onClick = { quickPicker = false; details = true }
                    )
                }
            }
        }
    }
    if (details) {
        ThemeColorDialog(hex, close = { details = false }) {
            select(it)
            details = false
        }
    }
}

@Composable
private fun QuickSwatch(swatch: ThemeSwatch, selected: Boolean, pick: () -> Unit) {
    Box(
        Modifier.size(48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = pick)
            .semantics { contentDescription = swatch.label },
        contentAlignment = Alignment.Center
    ) {
        val shape = RoundedCornerShape(8.dp)
        val ink = swatchInk(swatch.color)
        Box(
            Modifier.size(38.dp).background(swatch.color, shape)
                .then(if (selected) Modifier.border(2.dp, ink, shape) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = ink)
        }
    }
}

@Composable
private fun ThemeColorDialog(current: String?, close: () -> Unit, select: (String?) -> Unit) {
    val original = current ?: ThemeSwatch.AMBER.previewHex
    var preview by rememberSaveable { mutableStateOf(original) }
    var draft by rememberSaveable { mutableStateOf(preview) }
    val validHex = normalizeThemeHex(draft)
    val color = themeSeed(preview)
    val rgb = preview.toInt(16)

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Màu tùy chỉnh") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    Modifier.fillMaxWidth().height(58.dp).background(color, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("#$preview", color = swatchInk(color), style = MaterialTheme.typography.labelLarge)
                }
                listOf("Đỏ" to 16, "Lục" to 8, "Lam" to 0).forEach { (label, shift) ->
                    val value = (rgb shr shift) and 0xFF
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.width(34.dp), style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = value.toFloat(),
                            onValueChange = { component ->
                                val updated = (rgb and (0xFF shl shift).inv()) or (component.roundToInt() shl shift)
                                val hex = updated.toString(16).uppercase().padStart(6, '0')
                                preview = hex
                                draft = hex
                            },
                            modifier = Modifier.weight(1f).semantics { contentDescription = label },
                            valueRange = 0f..255f
                        )
                        Text(
                            value.toString(),
                            Modifier.width(32.dp).padding(start = 6.dp),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { input ->
                        draft = input.take(7)
                        normalizeThemeHex(draft)?.let { preview = it }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    prefix = if (draft.startsWith("#")) null else ({ Text("#") }),
                    label = { Text("Mã màu HEX") },
                    isError = draft.isNotEmpty() && validHex == null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(enabled = validHex != null, onClick = {
                validHex?.let { select(if (it == original) current else it) }
            }) { Text("Áp dụng") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } }
    )
}

private fun swatchInk(color: Color): Color =
    if (color.luminance() > .179f) Color.Black else Color.White
