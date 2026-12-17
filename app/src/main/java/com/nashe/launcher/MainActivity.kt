@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.nashe.launcher

import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.reflect.KProperty

data class App(val name: String, val pkg: String, val cls: String, val icon: ImageBitmap) { val key get() = "$pkg/$cls" }

class Prefs(c: Context) {
    private val s = c.getSharedPreferences("p", 0)
    class P<T>(private val s: SharedPreferences, private val k: String, def: T) {
        @Suppress("UNCHECKED_CAST")
        private val state = mutableStateOf((s.all[k] as T?) ?: def)
        operator fun getValue(t: Any?, p: KProperty<*>): T = state.value
        @Suppress("UNCHECKED_CAST")
        operator fun setValue(t: Any?, p: KProperty<*>, v: T) {
            state.value = v
            val e = s.edit()
            when (v) {
                is Int -> e.putInt(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Float -> e.putFloat(k, v)
                is Set<*> -> e.putStringSet(k, v as Set<String>)
            }
            e.apply()
        }
    }
    var welcomed by P(s, "welcomed", false)
    var style by P(s, "style", 0)
    var cols by P(s, "cols", 4)
    var size by P(s, "size", 56f)
    var round by P(s, "round", 30f)
    var blur by P(s, "blur", 24f)
    var labels by P(s, "labels", true)
    var mono by P(s, "mono", false)
    var anim by P(s, "anim", 0)
    var sound by P(s, "sound", 1)
    var wall by P(s, "wall", true)
    var fav by P(s, "fav", emptySet<String>())
    var hidden by P(s, "hidden", emptySet<String>())
}

val styles = listOf("Material 3", "Glass", "Neon", "AMOLED", "Закат")
val anims = listOf("Сжатие", "Вращение", "Прыжок", "Нет")
val sounds = listOf("Тихо", "Клик", "Пип", "Ретро")

class MainActivity : ComponentActivity() {
    private var homeSignal by mutableIntStateOf(0)
    private var apps by mutableStateOf(listOf<App>())
    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 35) }.getOrNull() }
    private lateinit var p: Prefs

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = Prefs(this)
        setContent {
            val dark = when {
                p.style == 0 && Build.VERSION.SDK_INT >= 31 -> dynamicDarkColorScheme(this)
                p.style == 2 -> darkColorScheme(primary = Color(0xFF00FFC8))
                p.style == 4 -> darkColorScheme(primary = Color(0xFFFF8A65))
                else -> darkColorScheme()
            }
            MaterialTheme(dark) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    if (p.welcomed) Home() else Welcome()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Thread {
            val list = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { App(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, it.activityInfo.name,
                    it.loadIcon(packageManager).toBitmap(144, 144).asImageBitmap()) }
                .sortedBy { it.name.lowercase() }
            runOnUiThread { apps = list }
        }.start()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); homeSignal++ }

    private fun beep() {
        val t = listOf(0, ToneGenerator.TONE_PROP_BEEP, ToneGenerator.TONE_PROP_ACK, ToneGenerator.TONE_DTMF_5)
        if (p.sound > 0) tone?.startTone(t[p.sound], 40)
    }

    private fun open(i: Intent) { runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    @Composable
    fun Welcome() {
        var page by remember { mutableIntStateOf(0) }
        val text = listOf("👋" to "Привет! Это твой лаунчер", "🎨" to "Долгое нажатие на часы открывает настройки",
            "🚀" to "Свайп вверх: все приложения.\nДолгое нажатие на значок: меню")
        val scale by rememberInfiniteTransition(label = "w").animateFloat(0.85f, 1.15f,
            infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "s")
        Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4A148C), Color(0xFF006064)))).padding(32.dp),
            Arrangement.Center, Alignment.CenterHorizontally) {
            Text(text[page].first, fontSize = 80.sp, modifier = Modifier.scale(scale))
            Spacer(Modifier.height(32.dp))
            Text(text[page].second, fontSize = 22.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(48.dp))
            Button({ beep(); if (page < 2) page++ else p.welcomed = true }) { Text(if (page < 2) "Дальше" else "Начать") }
        }
    }

    @Composable
    fun Home() {
        val pager = rememberPagerState { 2 }
        val grid = rememberLazyGridState()
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        var settings by remember { mutableStateOf(false) }
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
        LaunchedEffect(homeSignal) { settings = false; query = ""; pager.animateScrollToPage(0) }
        BackHandler { query = ""; scope.launch { pager.animateScrollToPage(0) } }

        val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
        val listBlur = if (grid.firstVisibleItemIndex > 0) 1.4f else 1f
        val radius = p.blur * pos * listBlur
        SideEffect {
            if (Build.VERSION.SDK_INT >= 31) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.also { it.blurBehindRadius = if (p.wall) (radius * 3).toInt() else 0 }
            }
        }
        val visible = apps.filter { it.key !in p.hidden }

        Box(Modifier.fillMaxSize()) {
            if (!p.wall) Wallpaper(Modifier.blur(radius.dp))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (p.style == 3) 0.35f + 0.65f * pos else 0.1f + 0.4f * pos)))
            VerticalPager(pager, Modifier.fillMaxSize().safeDrawingPadding()) { page ->
                if (page == 0) Column(Modifier.fillMaxSize().padding(16.dp).graphicsLayer { alpha = 1f - pos; scaleX = 1f - pos * 0.15f; scaleY = scaleX },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.padding(top = 32.dp).combinedClickable(onClick = {}, onLongClick = { beep(); settings = true }),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), fontSize = 76.sp, fontWeight = FontWeight.Thin)
                        Text(SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(now))
                        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                        Text(if (h in 5..11) "Доброе утро ☀️" else if (h in 12..17) "Добрый день 👋" else if (h in 18..22) "Добрый вечер 🌆" else "Доброй ночи 🌙",
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth().material().padding(8.dp), Arrangement.SpaceEvenly) {
                        val dock = visible.filter { it.key in p.fav }.take(4).ifEmpty { visible.take(4) }
                        dock.forEach { Icon(it, false) }
                    }
                    Text("⌃ свайп вверх", Modifier.padding(8.dp), fontSize = 12.sp)
                } else Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp).material(),
                        placeholder = { Text("Поиск приложений") }, singleLine = true)
                    LazyVerticalGrid(GridCells.Fixed(p.cols), state = grid, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(visible.filter { it.name.contains(query, true) }, key = { it.key }) { Icon(it, p.labels) }
                    }
                }
            }
        }
        if (settings) SettingsSheet { settings = false }
    }

    @Composable
    fun Wallpaper(m: Modifier) {
        val t by rememberInfiniteTransition(label = "bg").animateFloat(0f, 1f,
            infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "t")
        val c = when (p.style) {
            2 -> listOf(Color(0xFFFF00AA), Color(0xFF00FFC8))
            3 -> listOf(Color.Black, Color.Black)
            4 -> listOf(Color(0xFFFF7043), Color(0xFF7B1FA2))
            else -> listOf(Color(0xFF3F51B5), Color(0xFF009688))
        }
        Canvas(m.fillMaxSize().background(Color(0xFF080812))) {
            drawCircle(c[0], size.width * 0.55f, center.copy(x = size.width * t, y = size.height * 0.25f), 0.7f)
            drawCircle(c[1], size.width * 0.65f, center.copy(x = size.width * (1 - t), y = size.height * 0.75f), 0.6f)
        }
    }

    @Composable
    fun Modifier.material(): Modifier {
        val shape = RoundedCornerShape(28.dp)
        val cs = MaterialTheme.colorScheme
        return when (p.style) {
            1 -> clip(shape).background(Brush.verticalGradient(listOf(Color.White.copy(0.28f), Color.White.copy(0.08f))))
                .border(1.dp, Color.White.copy(0.45f), shape)
            2 -> clip(shape).background(Color.Black.copy(0.5f)).border(2.dp, cs.primary, shape)
            3 -> clip(shape).background(Color(0xFF111111))
            else -> clip(shape).background(cs.surfaceVariant.copy(0.85f))
        }
    }

    @Composable
    fun Icon(a: App, label: Boolean) {
        var menu by remember { mutableStateOf(false) }
        val src = remember { MutableInteractionSource() }
        val down by src.collectIsPressedAsState()
        val v by animateFloatAsState(if (down) 1f else 0f, spring(dampingRatio = 0.35f), label = "press")
        val haptic = LocalView.current
        Column(Modifier.combinedClickable(src, null,
            onClick = { beep(); open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(a.pkg, a.cls)) },
            onLongClick = { haptic.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = true }),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Image(a.icon, a.name, Modifier.size(p.size.dp).graphicsLayer {
                when (p.anim) {
                    0 -> { scaleX = 1f - v * 0.25f; scaleY = scaleX }
                    1 -> rotationZ = v * 45f
                    2 -> translationY = -v * 40f
                }
            }.clip(RoundedCornerShape(percent = p.round.toInt())),
                colorFilter = if (p.mono) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null)
            if (label) Text(a.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DropdownMenu(menu, { menu = false }) {
                fun item(t: String, f: () -> Unit) = @Composable { DropdownMenuItem({ Text(t) }, { menu = false; f() }) }
                item(if (a.key in p.fav) "Убрать из дока" else "В док") { p.fav = if (a.key in p.fav) p.fav - a.key else p.fav + a.key }()
                item("Скрыть") { p.hidden = p.hidden + a.key }()
                item("О приложении") { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}"))) }()
                item("Удалить") { open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}"))) }()
            }
        }
    }

    @Composable
    fun Chips(title: String, list: List<String>, sel: Int, set: (Int) -> Unit) {
        Text(title)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            list.forEachIndexed { i, n -> FilterChip(sel == i, { set(i); beep() }, { Text(n) }) }
        }
    }

    @Composable
    fun Range(title: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
        Text("$title: ${value.toInt()}")
        Slider(value, set, valueRange = range)
    }

    @Composable
    fun Toggle(title: String, value: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f)); Switch(value, set)
        }
    }

    @Composable
    fun SettingsSheet(close: () -> Unit) {
        ModalBottomSheet(close) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Chips("Материал", styles, p.style) { p.style = it }
                    Chips("Анимация значков", anims, p.anim) { p.anim = it }
                    Chips("Звук", sounds, p.sound) { p.sound = it }
                    Range("Колонки", p.cols.toFloat(), 3f..6f) { p.cols = Math.round(it) }
                    Range("Размер значков", p.size, 36f..72f) { p.size = it }
                    Range("Скругление", p.round, 0f..50f) { p.round = it }
                    Range("Блюр", p.blur, 0f..40f) { p.blur = it }
                    Toggle("Подписи", p.labels) { p.labels = it }
                    Toggle("Монохромные значки", p.mono) { p.mono = it }
                    Toggle("Обои телефона", p.wall) { p.wall = it }
                    TextButton({ p.hidden = emptySet() }) { Text("Вернуть скрытые") }
                    TextButton({ p.welcomed = false; close() }) { Text("Показать приветствие") }
                    TextButton({ open(Intent(Settings.ACTION_HOME_SETTINGS)) }) { Text("Сделать лаунчером по умолчанию") }
                }
            }
        }
    }
}
