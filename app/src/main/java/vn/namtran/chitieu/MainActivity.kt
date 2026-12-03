package vn.namtran.chitieu

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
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
    HOME("Tổng quan", Icons.Outlined.Dashboard),
    ENTRIES("Giao dịch", Icons.Outlined.SwapHoriz),
    REPORTS("Thống kê", Icons.Outlined.DonutLarge),
    SETTINGS("Cài đặt", Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    private val access = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ExpenseApplication
        setContent {
            ExpenseScreen(app, access.value) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
    }

    override fun onResume() {
        super.onResume()
        access.value = hasListenerAccess()
    }
}

@Composable
private fun ExpenseScreen(app: ExpenseApplication, access: Boolean, openAccess: () -> Unit) {
    val entries by app.store.entries.collectAsStateWithLifecycle(initialValue = emptyList())
    val date = today()
    val monthly = remember(entries, date) { summarize(entries, Interval.MONTH.period(date)) }
    val palette = balancePalette(balanceTone(monthly.net), isSystemInDarkTheme())
    MaterialTheme(colorScheme = palette.scheme) {
        ExpenseApp(app, entries, date, monthly, palette, access, openAccess)
    }
}

@Composable
private fun ExpenseApp(
    app: ExpenseApplication, entries: List<Entry>, date: LocalDate, monthly: Report,
    palette: BalancePalette, access: Boolean, openAccess: () -> Unit
) {
    val labels by app.store.labels.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories = (DEFAULT_CATEGORIES + labels.filter { it.group == "category" }.map { it.name } +
        entries.map { it.category }).distinct()
    val tags = (labels.filter { it.group == "tag" }.map { it.name } + entries.flatMap { it.tags }).distinct()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Destination.HOME) }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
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

    fun showEntry(id: String) { editorId = id }
    BackHandler(tab != Destination.HOME) { tab = Destination.HOME }

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = { BottomBar(tab) { tab = it } },
        floatingActionButton = {
            AnimatedVisibility(
                visible = tab == Destination.HOME || tab == Destination.ENTRIES,
                enter = fadeIn(tween(TAB_ENTER_MS)) + scaleIn(tween(TAB_ENTER_MS, easing = SettleEasing), initialScale = .93f),
                exit = fadeOut(tween(TAB_EXIT_MS))
            ) {
                FloatingActionButton(
                    onClick = { adding = true }, containerColor = palette.heroStart, contentColor = palette.heroText
                ) { Icon(Icons.Outlined.Add, "Thêm giao dịch") }
            }
        }
    ) { padding ->
        val color = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(color.surfaceVariant, color.background, color.background)
        ))) {
            val travel = with(LocalDensity.current) { 16.dp.roundToPx() }
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (fadeIn(tween(TAB_ENTER_MS)) +
                        slideInHorizontally(tween(TAB_ENTER_MS, easing = SettleEasing)) { direction * travel })
                        .togetherWith(fadeOut(tween(TAB_EXIT_MS)))
                },
                label = "expense tab"
            ) { destination ->
                tabState.SaveableStateProvider(destination.name) {
                    when (destination) {
                        Destination.HOME -> Dashboard(entries, date, monthly, palette, padding, ::showEntry) {
                            search = ""
                            filterKind = null
                            filterCategory = null
                            filterSource = null
                            filterTags = arrayListOf()
                            setPeriod(null)
                            confirmedOnly = false
                            pendingOnly = true
                            tab = Destination.ENTRIES
                        }
                        Destination.ENTRIES -> History(
                            entries, categories, tags, padding, search, { search = it }, filterKind, { filterKind = it },
                            filterCategory, { filterCategory = it }, filterSource, { filterSource = it }, filterTags,
                            { name -> filterTags = ArrayList(if (name in filterTags) filterTags - name else filterTags + name) },
                            pendingOnly, { pendingOnly = it; confirmedOnly = false },
                            confirmedOnly, { confirmedOnly = false }, periodFilter, ::setPeriod, ::showEntry
                        )
                        Destination.REPORTS -> Reports(entries, padding) { period, category ->
                            filterKind = Kind.EXPENSE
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
                            app, access, openAccess, categories, tags, padding
                        )
                    }
                }
            }
        }
    }

    val selected = entries.firstOrNull { it.id == editorId }
    if (adding || selected != null) {
        EntryEditor(
            entry = selected, categories = categories, savedTags = tags,
            onClose = { editorId = null; adding = false },
            onSave = { value ->
                scope.launch {
                    if (selected == null) app.store.addEntry(value) else app.store.update(value)
                    editorId = null
                    adding = false
                }
            },
            onDelete = selected?.let { { scope.launch { app.store.delete(it.id); editorId = null } } }
        )
    }
}

@Composable
private fun BottomBar(active: Destination, select: (Destination) -> Unit) {
    val color = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(30.dp)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.widthIn(max = 276.dp).fillMaxWidth().height(56.dp)
                .shadow(3.dp, shape).clip(shape).background(Brush.verticalGradient(
                    listOf(color.surface.copy(alpha = .96f), color.surfaceVariant.copy(alpha = .90f))
                ))
                .border(1.dp, color.outline.copy(alpha = .35f), shape)
                .selectableGroup().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Destination.entries.forEach { destination ->
                val selected = active == destination
                val interactions = remember { MutableInteractionSource() }
                val pressed by interactions.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = when {
                        selected && pressed -> 1.08f
                        selected -> 1.24f
                        pressed -> .85f
                        else -> 1f
                    },
                    animationSpec = tween(if (pressed) TOUCH_MS else TAB_ENTER_MS, easing = SettleEasing),
                    label = "tab icon scale"
                )
                val highlight by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f, animationSpec = tween(TAB_ENTER_MS),
                    label = "tab highlight"
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(shape).selectable(
                        selected = selected, interactionSource = interactions, indication = null,
                        role = Role.Tab, onClick = { select(destination) }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(width = 46.dp, height = 36.dp)
                        .graphicsLayer { alpha = highlight; scaleX = .84f + highlight * .16f }
                        .background(color.secondaryContainer, RoundedCornerShape(18.dp)))
                    Icon(
                        destination.icon, destination.title,
                        Modifier.size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                        tint = if (selected) color.primary else color.onSurfaceVariant
                    )
                }
            }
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

@Composable
private fun Dashboard(
    entries: List<Entry>, date: LocalDate, report: Report, palette: BalancePalette,
    padding: PaddingValues, open: (String) -> Unit, review: () -> Unit
) {
    val pending = entries.count { it.pending }
    LazyColumn(contentPadding = screenPadding(padding, 78), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item { ScreenTitle("Tổng quan", "Tháng ${date.monthValue} / ${date.year}") }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(palette.heroStart, palette.heroEnd))).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Chênh lệch tháng này", color = palette.heroText, style = MaterialTheme.typography.titleSmall)
                Text(signedVnd(report.net), color = palette.heroText, style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AmountCell("Tổng thu", report.income, Modifier.weight(1f), heroText = palette.heroText)
                    AmountCell("Tổng chi", report.expense, Modifier.weight(1f), heroText = palette.heroText)
                }
            }
        }
        if (pending > 0) item {
            OutlinedButton(onClick = review, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Notifications, null)
                Spacer(Modifier.width(8.dp))
                Text("$pending giao dịch cần xem lại")
            }
        }
        item { Text("Giao dịch gần đây", style = MaterialTheme.typography.titleLarge) }
        if (entries.isEmpty()) item { EmptyCard("Chưa có giao dịch", "Dùng nút + để ghi lại khoản thu hoặc chi đầu tiên.") }
        items(entries.take(8), key = { it.id }) { entry ->
            EntryCard(entry, Modifier.animateItem()) { open(entry.id) }
        }
    }
}

@Composable
internal fun AmountCell(title: String, value: Long, modifier: Modifier = Modifier, heroText: Color? = null, signed: Boolean = false) {
    val localPalette = if (signed) balancePalette(balanceTone(value), isSystemInDarkTheme()).scheme else MaterialTheme.colorScheme
    val foreground = heroText ?: localPalette.onSurface
    Surface(modifier, shape = RoundedCornerShape(16.dp), color =
        if (heroText != null) Color.White.copy(alpha = .22f) else localPalette.surfaceVariant) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = foreground, style = MaterialTheme.typography.labelMedium)
            Text(if (signed) signedVnd(value) else vnd(value), color = foreground, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun EntryCard(entry: Entry, modifier: Modifier = Modifier, open: () -> Unit) {
    Card(onClick = open, modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface
    )) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(15.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Icon(when (entry.type) {
                    Kind.INCOME -> Icons.Outlined.SouthWest
                    Kind.EXPENSE -> Icons.Outlined.NorthEast
                    Kind.TRANSFER -> Icons.Outlined.SwapHoriz
                }, entry.type.label, Modifier.padding(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.note.ifBlank { entry.category }, style = MaterialTheme.typography.titleMedium)
                val subtitle = entry.date().format(displayDate) + if (entry.note.isBlank()) "" else " · "+entry.category
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                if (entry.tags.isNotEmpty()) Text(entry.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                if (entry.pending) Text("Cần xem lại · ${entry.source}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            val sign = when (entry.type) { Kind.INCOME -> "+"; Kind.EXPENSE -> "−"; Kind.TRANSFER -> "" }
            Text(sign + vnd(entry.amount), style = MaterialTheme.typography.labelLarge)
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
