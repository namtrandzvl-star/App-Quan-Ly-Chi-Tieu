package vn.namtran.chitieu

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

internal fun today(): LocalDate = LocalDate.now(VIETNAM)
internal val displayDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")
internal fun Entry.date(): LocalDate = Instant.ofEpochMilli(at).atZone(VIETNAM).toLocalDate()

enum class Destination(val title: String, val icon: ImageVector) {
    HOME("Tổng quan", Icons.Rounded.Dashboard),
    ENTRIES("Giao dịch", Icons.AutoMirrored.Rounded.ReceiptLong),
    REPORTS("Thống kê", Icons.Rounded.DonutLarge),
    SETTINGS("Cài đặt", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    private val access = mutableStateOf(false)
    private var reviewTarget by mutableStateOf<ReviewTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readReviewIntent(intent)
        val app = application as ExpenseApplication
        setContent {
            ExpenseScreen(app, access.value, reviewTarget, { reviewTarget = null }) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readReviewIntent(intent)
        setIntent(intent)
    }

    private fun readReviewIntent(intent: Intent?) {
        ReviewTarget.from(intent)?.let { target ->
            reviewTarget = target
            intent?.action = null
        }
    }

    override fun onResume() {
        super.onResume()
        access.value = hasListenerAccess()
        val app = application as ExpenseApplication
        app.reviewNotifications.refresh()
        BillReminders.updateAsync(app)
    }
}

@Composable
private fun ExpenseScreen(
    app: ExpenseApplication, access: Boolean, reviewTarget: ReviewTarget?,
    consumeReviewTarget: () -> Unit, openAccess: () -> Unit
) {
    val storedEntries by app.store.entries.collectAsStateWithLifecycle(initialValue = emptyList())
    val entries = remember(storedEntries) { visibleCashEntries(storedEntries) }
    val date = today()
    val monthly = remember(entries, date) { summarize(entries, Interval.MONTH.period(date)) }
    val openingAssets by app.store.openingAssets.collectAsStateWithLifecycle(initialValue = null)
    val themeColor by app.themeColor.collectAsStateWithLifecycle()
    val dark = isSystemInDarkTheme()
    val palette = remember(dark, themeColor) { balancePalette(dark, themeColor) }
    MaterialTheme(colorScheme = palette.scheme) {
        ExpenseApp(app, entries, date, monthly, openingAssets, palette, themeColor, access, reviewTarget, consumeReviewTarget, openAccess)
    }
}

@Composable
private fun ExpenseApp(
    app: ExpenseApplication, entries: List<Entry>, date: LocalDate, monthly: Report,
    openingAssets: OpeningAssets?, palette: BalancePalette, themeColor: String?, access: Boolean,
    reviewTarget: ReviewTarget?, consumeReviewTarget: () -> Unit, openAccess: () -> Unit
) {
    val labels by app.store.labels.collectAsStateWithLifecycle(initialValue = emptyList())
    val budgets by app.store.budgets.collectAsStateWithLifecycle(initialValue = emptyList())
    val usage = remember(budgets, monthly) { budgetUsage(budgets, monthly) }
    val postingAllowed by app.reviewNotifications.postingAllowed.collectAsStateWithLifecycle()
    val floating by app.reviewNotifications.floating.collectAsStateWithLifecycle()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.reviewNotifications.refresh()
    }
    val requestNotifications: (() -> Unit)? = if (Build.VERSION.SDK_INT >= 33 && floating && !postingAllowed) {
        { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    } else null
    val categories = remember(labels, entries) {
        (DEFAULT_CATEGORIES + labels.filter { it.group == "category" }.map { it.name } +
            entries.flatMap { it.categoryAmounts().map(Allocation::category) }).distinct()
    }
    val tags = remember(labels, entries) {
        (labels.filter { it.group == "tag" }.map { it.name } + entries.flatMap { it.tags }).distinct()
    }
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    fun feedback(text: String) {
        scope.launch {
            messages.currentSnackbarData?.dismiss()
            messages.showSnackbar(text)
        }
    }
    var tab by rememberSaveable { mutableStateOf(Destination.HOME) }
    var previousTab by remember { mutableStateOf(tab) }
    val tabOffset = remember(tab) {
        Animatable(tab.ordinal.compareTo(previousTab.ordinal).toFloat())
    }
    LaunchedEffect(tabOffset) {
        previousTab = tab
        if (tabOffset.value != 0f) {
            tabOffset.animateTo(0f, tween(TAB_ENTER_MS, easing = SettleEasing))
        }
    }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var copyFrom by rememberSaveable { mutableStateOf<String?>(null) }
    var editingOpeningAssets by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var filterKind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var filterCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var filterSource by rememberSaveable { mutableStateOf<String?>(null) }
    var filterTags by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var filterFrom by rememberSaveable { mutableStateOf<Long?>(null) }
    var filterUntil by rememberSaveable { mutableStateOf<Long?>(null) }
    val periodFilter = filterFrom?.let { from -> filterUntil?.let { Period(Instant.ofEpochMilli(from), Instant.ofEpochMilli(it)) } }
    fun setPeriod(period: Period?) {
        filterFrom = period?.from?.toEpochMilli()
        filterUntil = period?.until?.toEpochMilli()
    }
    var confirmedOnly by rememberSaveable { mutableStateOf(false) }
    val tabState = rememberSaveableStateHolder()
    var pendingOnly by rememberSaveable { mutableStateOf(false) }

    fun openReview(target: ReviewTarget) {
        editorId = null
        adding = false
        copyFrom = null
        editingOpeningAssets = false
        search = ""
        filterKind = null
        filterSource = null
        filterTags = arrayListOf()
        setPeriod(null)
        filterCategory = UNCATEGORIZED.takeIf { target == ReviewTarget.CATEGORY }
        confirmedOnly = target == ReviewTarget.CATEGORY
        pendingOnly = target == ReviewTarget.PENDING
        tab = Destination.ENTRIES
    }

    LaunchedEffect(reviewTarget) {
        reviewTarget?.let {
            openReview(it)
            consumeReviewTarget()
        }
    }

    fun confirmEntry(id: String) {
        scope.launch {
            if (app.store.confirm(id) > 0) feedback("Đã xác nhận giao dịch")
        }
    }

    fun confirmAllEntries() {
        scope.launch {
            val count = app.store.confirmAll()
            if (count > 0) feedback("Đã xác nhận $count giao dịch")
        }
    }

    fun showEntry(id: String) { editorId = id }
    BackHandler(tab != Destination.HOME) { tab = Destination.HOME }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(messages) },
        bottomBar = { BottomBar(tab) { tab = it } },
        floatingActionButton = {
            AnimatedVisibility(
                visible = tab == Destination.HOME || tab == Destination.ENTRIES,
                enter = fadeIn(tween(180, easing = SettleEasing)),
                exit = fadeOut(tween(120))
            ) {
                val shape = RoundedCornerShape(18.dp)
                Surface(
                    onClick = { adding = true },
                    modifier = Modifier.size(56.dp),
                    shape = shape,
                    color = palette.heroStart,
                    contentColor = palette.heroText
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, "Thêm giao dịch")
                    }
                }
            }
        }
    ) { padding ->
        val color = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(color.surfaceVariant, color.background, color.background)
        ))) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                translationX = 16.dp.toPx() * tabOffset.value
            }) {
                val destination = tab
                tabState.SaveableStateProvider(destination.name) {
                    when (destination) {
                        Destination.HOME -> Dashboard(
                            entries, date, monthly, openingAssets, usage, palette, padding, ::showEntry, ::confirmEntry,
                            editOpeningAssets = { editingOpeningAssets = true }, review = ::openReview,
                            requestNotifications = requestNotifications
                        )
                        Destination.ENTRIES -> History(
                            entries, categories, tags, padding, search, { search = it }, filterKind, { filterKind = it },
                            filterCategory, { filterCategory = it }, filterSource, { filterSource = it }, filterTags,
                            { name -> filterTags = ArrayList(if (name in filterTags) filterTags - name else filterTags + name) },
                            pendingOnly, { pendingOnly = it; confirmedOnly = false },
                            confirmedOnly, { confirmedOnly = false }, periodFilter,
                            {
                                setPeriod(null)
                                filterKind = null
                                filterCategory = null
                                confirmedOnly = false
                            },
                            ::confirmEntry, ::confirmAllEntries, ::showEntry
                        )
                        Destination.REPORTS -> Reports(entries, padding) { period, kind, category ->
                            filterKind = kind
                            filterCategory = category
                            setPeriod(period)
                            confirmedOnly = true
                            pendingOnly = false
                            search = ""
                            filterSource = null
                            filterTags = arrayListOf()
                            tab = Destination.ENTRIES
                        }
                        Destination.SETTINGS -> PreferencesScreen(
                            app, access, openAccess, categories, tags, themeColor, usage, padding, ::feedback
                        )
                    }
                }
            }
        }
    }

    if (editingOpeningAssets) {
        OpeningAssetsDialog(openingAssets, close = { editingOpeningAssets = false }) { bank, cash ->
            scope.launch {
                app.store.saveOpeningAssets(bank, cash)
                editingOpeningAssets = false
                feedback("Đã lưu tài sản ban đầu")
            }
        }
    }

    val selected = entries.firstOrNull { it.id == editorId }
    val template = entries.firstOrNull { it.id == copyFrom }
    if (adding || selected != null) {
        key(selected?.id, copyFrom) {
            EntryEditor(
                entry = selected, categories = categories, savedTags = tags, template = template,
                onCopy = selected?.takeUnless { it.pending }?.let { original ->
                    { editorId = null; copyFrom = original.id; adding = true }
                },
                onClose = { editorId = null; adding = false; copyFrom = null },
                onSave = { value ->
                    scope.launch {
                        if (selected == null) app.store.addEntry(value) else app.store.update(value)
                        editorId = null
                        adding = false
                        copyFrom = null
                        feedback(if (selected?.pending == true) "Đã xác nhận giao dịch" else "Đã lưu giao dịch")
                    }
                },
                onDelete = selected?.let { entry ->
                    { scope.launch { app.store.delete(entry.id); editorId = null; feedback("Đã xóa giao dịch") } }
                }
            )
        }
    }
}

internal fun screenPadding(padding: PaddingValues, end: Int = 22) = PaddingValues(
    top = padding.calculateTopPadding() + 19.dp,
    bottom = padding.calculateBottomPadding() + end.dp,
    start = 20.dp,
    end = 20.dp
)

@Composable
internal fun ScreenTitle(title: String, description: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
        description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Dashboard(
    entries: List<Entry>, date: LocalDate, report: Report, openingAssets: OpeningAssets?, usage: List<BudgetUsage>, palette: BalancePalette,
    padding: PaddingValues, open: (String) -> Unit, confirm: (String) -> Unit,
    editOpeningAssets: () -> Unit, review: (ReviewTarget) -> Unit, requestNotifications: (() -> Unit)?
) {
    val pending = remember(entries) { entries.count { it.pending } }
    val uncategorized = remember(entries) { entries.count { !it.pending && it.hasCategory(UNCATEGORIZED) } }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(top = padding.calculateTopPadding()),
        contentPadding = screenPadding(PaddingValues(bottom = padding.calculateBottomPadding()), 78),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        item { ScreenTitle("Tổng quan", "Tháng ${date.monthValue} / ${date.year}") }
        stickyHeader {
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(palette.heroStart, palette.heroEnd))).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Chênh lệch tháng này", color = palette.heroText, style = MaterialTheme.typography.titleSmall)
                MotionText(signedVnd(report.net), color = palette.heroText, style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AmountCell("Tổng thu", report.income, Modifier.weight(1f), heroText = palette.heroText)
                    AmountCell("Tổng chi", report.expense, Modifier.weight(1f), heroText = palette.heroText)
                }
            }
        }
        if (pending > 0) item {
            OutlinedButton(onClick = { review(ReviewTarget.PENDING) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Notifications, null)
                Spacer(Modifier.width(8.dp))
                Text("$pending giao dịch cần xem lại")
            }
        }
        if (uncategorized > 0) item {
            OutlinedButton(onClick = { review(ReviewTarget.CATEGORY) }, modifier = Modifier.fillMaxWidth()) {
                CategoryIcon(UNCATEGORIZED)
                Spacer(Modifier.width(8.dp))
                Text("$uncategorized giao dịch chưa phân loại")
            }
        }
        if (requestNotifications != null) item {
            OutlinedButton(onClick = requestNotifications, modifier = Modifier.fillMaxWidth()) {
                Text("Cho phép thông báo nhắc việc")
            }
        }
        item { OpeningAssetsCard(openingAssets, editOpeningAssets) }
        if (usage.isNotEmpty()) item { DashboardBudgets(usage) }
        item { Text("Giao dịch gần đây", style = MaterialTheme.typography.titleLarge) }
        if (entries.isEmpty()) item { EmptyCard("Chưa có giao dịch", "Dùng nút + để ghi lại khoản thu hoặc chi đầu tiên.") }
        items(entries.take(8), key = { it.id }) { entry ->
            EntryCard(entry, Modifier.animateItem(), confirm = { confirm(entry.id) }) { open(entry.id) }
        }
    }
}

@Composable
internal fun AmountCell(title: String, value: Long, modifier: Modifier = Modifier, heroText: Color? = null, signed: Boolean = false) {
    val localPalette = MaterialTheme.colorScheme
    val foreground = heroText ?: localPalette.onSurface
    Surface(modifier, shape = RoundedCornerShape(16.dp), color =
        if (heroText != null) Color.White.copy(alpha = .22f) else localPalette.surfaceVariant) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = foreground, style = MaterialTheme.typography.labelMedium)
            MotionText(if (signed) signedVnd(value) else vnd(value), color = foreground, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun EntryCard(entry: Entry, modifier: Modifier, confirm: () -> Unit, open: () -> Unit) {
    Card(modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface
    )) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(onClick = open).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(15.dp), color = cashFlowIconBackground(entry.type)) {
                    CashFlowIcon(entry.type, entry.type.label, Modifier.padding(12.dp).size(24.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(entry.note.ifBlank { if (entry.allocations.isEmpty()) entry.category else "Khoản chi đã chia" },
                        style = MaterialTheme.typography.titleMedium)
                    val subtitle = entry.date().format(displayDate) + if (entry.note.isBlank() || entry.allocations.isNotEmpty()) "" else " · "+entry.category
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    if (entry.allocations.isNotEmpty()) {
                        Text(entry.allocations.joinToString(" · ") { part -> part.category + " " + vnd(part.amount) },
                            style = MaterialTheme.typography.bodySmall, maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    if (entry.tags.isNotEmpty()) Text(entry.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    if (entry.pending) Text("Cần xem lại · ${entry.source}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                val sign = when (entry.type) { Kind.INCOME -> "+"; Kind.EXPENSE -> "−"; Kind.TRANSFER -> "" }
                Text(sign + vnd(entry.amount), style = MaterialTheme.typography.labelLarge)
            }
            if (entry.pending) {
                IconButton(onClick = confirm) {
                    Icon(Icons.Rounded.Check, "Xác nhận nhanh ${vnd(entry.amount)}", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
internal fun EmptyCard(title: String, text: String) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
