package vn.namtran.chitieu

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test

class VietnameseEntryUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun editorAndSearchAcceptVietnameseEdits() {
        compose.onNodeWithContentDescription("Thêm giao dịch").performClick()
        val fields = compose.onAllNodes(hasSetTextAction()).assertCountEquals(3)
        val note = fields[1]
        val tags = fields[2]

        note.performClick().performTextInput("Tiền nước và cà phê")
        note.assertTextContains("Tiền nước và cà phê", substring = false)
        note.performTextReplacement("Điện thoại đã sửa")
        note.assertTextContains("Điện thoại đã sửa", substring = false)
        tags.performClick().performTextInput("Hóa đơn, Đồ uống")
        tags.assertTextContains("Hóa đơn, Đồ uống", substring = false)

        compose.onNodeWithText("Hủy").performClick()
        compose.onNodeWithContentDescription("Giao dịch").performClick()
        compose.onNodeWithText("Chọn kỳ").assertDoesNotExist()
        val search = compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)[0]
        search.performClick().performTextInput("Cà phê")
        search.assertTextContains("Cà phê", substring = false)
    }
}
