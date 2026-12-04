package vn.namtran.chitieu

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.intl.LocaleList

@Composable
internal fun VietnameseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    limit: Int? = null,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null
) {
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    val displayed = if (input.text == value) input else TextFieldValue(value, TextRange(value.length))
    SideEffect {
        if (displayed != input) input = displayed
    }
    OutlinedTextField(
        value = displayed,
        onValueChange = { next ->
            // Leave the IME's composition and caret intact until it commits the current syllable.
            val accepted = if (limit != null && next.composition == null &&
                next.text.codePointCount(0, next.text.length) > limit
            ) next.copy(text = limitVietnameseText(next.text, limit)) else next
            input = accepted
            onValueChange(accepted.text)
        },
        modifier = modifier,
        label = { Text(label) },
        singleLine = singleLine,
        isError = isError,
        supportingText = supportingText,
        keyboardOptions = KeyboardOptions(
            hintLocales = LocaleList("vi-VN"),
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default
        )
    )
}
