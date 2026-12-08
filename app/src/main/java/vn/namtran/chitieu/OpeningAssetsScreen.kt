package vn.namtran.chitieu

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun OpeningAssetsCard(assets: OpeningAssets?, edit: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tài sản ban đầu", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = edit) { Text(if (assets == null) "Nhập số dư" else "Sửa số dư") }
            }
            AssetLine("Tiền tài khoản", assets?.bank ?: 0, Icons.Outlined.AccountBalance)
            AssetLine("Ví tiền mặt", assets?.cash ?: 0, Icons.Outlined.AccountBalanceWallet)
        }
    }
}

@Composable
private fun AssetLine(label: String, amount: Long, icon: ImageVector) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f))
        Text(vnd(amount), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun OpeningAssetsDialog(assets: OpeningAssets?, close: () -> Unit, save: (Long, Long) -> Unit) {
    var bank by rememberSaveable { mutableStateOf(assets?.bank?.toString().orEmpty()) }
    var cash by rememberSaveable { mutableStateOf(assets?.cash?.toString().orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Tài sản ban đầu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nhập số dư bạn có trước khi ghi các giao dịch đầu tiên.")
                AssetField("Tiền tài khoản", bank, Icons.Outlined.AccountBalance) { bank = it }
                AssetField("Ví tiền mặt", cash, Icons.Outlined.AccountBalanceWallet) { cash = it }
            }
        },
        confirmButton = {
            Button(enabled = !saving, onClick = {
                saving = true
                save(bank.toLongOrNull() ?: 0, cash.toLongOrNull() ?: 0)
            }) { Text("Lưu số dư") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } }
    )
}

@Composable
private fun AssetField(label: String, value: String, icon: ImageVector, change: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> change(text.filter { it in '0'..'9' }.take(12)) },
        label = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        suffix = { Text("₫") },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true
    )
}
