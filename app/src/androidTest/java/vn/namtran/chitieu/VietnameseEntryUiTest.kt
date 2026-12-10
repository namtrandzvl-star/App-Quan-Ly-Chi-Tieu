package vn.namtran.chitieu

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VietnameseEntryUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun copyingAnImportedEntryCreatesANewManualEntry() {
        val app = compose.activity.application as ExpenseApplication
        val original = Entry(newEntryId(), 54_321, Kind.EXPENSE, System.currentTimeMillis(),
            "Đi lại", note = "Giao dịch mẫu để sao chép", source = "Sao kê CSV", fingerprint = newEntryId())
        runBlocking { app.store.addEntry(original) }
        try {
            compose.onNodeWithContentDescription("Giao dịch").performClick()
            val search = compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)[0]
            search.performTextReplacement(original.note)
            val entryRow = hasText(original.note) and hasClickAction() and !hasSetTextAction()
            compose.waitUntil(10_000) { compose.onAllNodes(entryRow).fetchSemanticsNodes().size == 1 }
            compose.onNode(entryRow).performClick()
            compose.onNodeWithText("Sao chép giao dịch").performScrollTo().performClick()
            compose.onNodeWithText("Thêm giao dịch").assertExists()
            compose.onNode(hasSetTextAction() and hasText("Số tiền (₫)"))
                .assertTextContains(original.amount.toString(), substring = false)
            compose.onNodeWithText("Lưu").performClick()
            compose.waitUntil(5_000) {
                runBlocking { app.store.currentEntries().count { it.note == original.note } } == 2
            }
            val copy = runBlocking { app.store.currentEntries().single { it.note == original.note && it.id != original.id } }
            assertEquals(original.amount, copy.amount)
            assertEquals(original.category, copy.category)
            assertEquals("Nhập tay", copy.source)
            assertNull(copy.fingerprint)
        } finally {
            runBlocking { app.store.currentEntries().filter { it.note == original.note }.forEach { app.store.delete(it.id) } }
        }
    }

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
