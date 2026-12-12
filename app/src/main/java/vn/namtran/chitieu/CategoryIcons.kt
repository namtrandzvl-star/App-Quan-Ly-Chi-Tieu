package vn.namtran.chitieu

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LabelOff
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun CategoryIcon(name: String, modifier: Modifier = Modifier.size(20.dp)) {
    val icon = remember(name) {
        when (foldVietnamese(name)) {
            "an uong" -> Icons.Outlined.Restaurant
            "di lai" -> Icons.Outlined.DirectionsCar
            "mua sam" -> Icons.Outlined.ShoppingBag
            "hoa don" -> Icons.AutoMirrored.Outlined.ReceiptLong
            "suc khoe" -> Icons.Outlined.FavoriteBorder
            "giai tri" -> Icons.Outlined.SportsEsports
            "thu nhap" -> Icons.Outlined.Payments
            "chua phan loai" -> Icons.AutoMirrored.Outlined.LabelOff
            else -> Icons.Outlined.Category
        }
    }
    Icon(icon, contentDescription = null, modifier = modifier, tint = MaterialTheme.colorScheme.primary)
}
