/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module

import android.content.SharedPreferences
import android.os.Bundle
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.Surface
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import plus.xiaoi.module.RootShell
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.ToolCatalog
import plus.xiaoi.module.core.config.ConfigProvider
import plus.xiaoi.module.core.config.ModelPreferences
import plus.xiaoi.module.ui.AboutScreen
import plus.xiaoi.module.ui.BridgeCard
import plus.xiaoi.module.ui.BridgeRepo
import plus.xiaoi.module.ui.Dest
import plus.xiaoi.module.ui.Detail
import plus.xiaoi.module.ui.EnhanceScreen
import plus.xiaoi.module.ui.HomeScreen
import plus.xiaoi.module.ui.LogsScreen
import plus.xiaoi.module.ui.MemoryCard
import plus.xiaoi.module.ui.ModelCard
import plus.xiaoi.module.ui.ModelTestScreen
import plus.xiaoi.module.ui.SupportScreen
import plus.xiaoi.module.ui.UsageCard
import plus.xiaoi.module.ui.XiaoiIcons
import plus.xiaoi.module.ui.theme.XiaoiTheme

/**
 * 设置页外壳。
 *
 * 两层结构：
 * - 一级：三个标签页（主页 / 配置 / 关于），底栏是 M3 Expressive 的
 *   `ShortNavigationBar`。按官方 Compose 导航栏示例直接更新选中页，切换走 M3
 *   fade-through（先淡出 90ms、再淡入并放大 92%→100% 共 210ms）；不再用
 *   `HorizontalPager` 的横向滚动，避免跨页滚动时重组/布局造成的卡顿，也符合底栏
 *   不配横向滑动的规范。已访问的页面常驻组合树，切回时不会重新加载或闪烁。
 * - 二级：从行卡片点进去的详情页（模型参数 / 记忆 / MCP / 日志），顶栏带返回箭头，
 *   底部不放导航栏——用户是进来改一件事的
 */
class MainActivity : ComponentActivity() {

    // 从后台回到前台时递增，Compose 侧并进 reloadKey 触发一次重新拉取 MCP 状态。
    // 页面常驻不重建（预测性返回要能看见上一级），所以离开再回来时如果不主动刷新，
    // 主页会一直显示离开前的旧快照（踩过：小爱侧 hook 已装好，App 仍显示「模型重定向未安装」）。
    private var foregroundTick by mutableIntStateOf(0)
    private var firstResume = true

    override fun onResume() {
        super.onResume()
        // 首次 onResume 紧随 onCreate：首屏加载已经在 LaunchedEffect 里做过了，
        // 这里跳过，避免开局连打两次 MCP。
        if (firstResume) {
            firstResume = false
        } else {
            foregroundTick++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XiaoiTheme {
                val fg = foregroundTick
                // 模块配置读不到也照样进主界面：主页会显示「不可运行 + 原因」，
                // 其余页面（版本、适配列表）仍可查看。
                XiaoiApp((application as ModuleApplication).preferences, fg)
            }
        }
    }
}

// ------------------------------------------------------- 预测性返回的动效参数
//
// 照 Google「全屏表面」规范（不是共享元素那套带 x/y 位移的）：
// https://developer.android.com/design/ui/mobile/guides/patterns/predictive-back
//
//   退出面缩放  100% → 90%
//   进入面缩放  110% → 100%
//   退出面透明度 100% → 0%   到 35% 处已经全透明
//   进入面透明度   0% → 100%  35% 之后才开始淡入
//
// 关键就是 35% 这个 fade-through 阈值：退出面在 35% 已经看不见，进入面才从这一帧开始淡入，
// 所以任意一帧只有一层可见。以前两层同时带透明度（退出面只降到 70%）、还右移 18%，
// 两张页面的文字就叠在了一起——真机上就是「一二级页面显示冲突」。
// 插值器 (.1, .1, 0, 1) 与 SystemUI 的动画一致。
private const val BackFadeThrough = 0.35f

/**
 * 提示条（Snackbar）的展示时长。
 *
 * 提示条会压在底栏上，显示期间底栏点不到；Material3 只提供 Short(4s) / Long(10s) /
 * Indefinite，没有自定义毫秒数，所以统一用 Indefinite 并在该时长后手动关掉。
 */
private const val HintDurationMs = 1500L

/** 应用反馈投递到超级岛：固定同一个 id，连续反馈更新同一条岛，不叠通知。 */
private const val FeedbackIslandId = "xiaoi-plus"

/** 反馈岛停留时长（毫秒），到点用 op=clear 收起。 */
private const val IslandHintMs = 3000L

/**
 * 反馈岛标题（岛上右侧大字）就是提示本身：带 ✅ 前缀，不再硬编码岛文案。
 * 超过契约建议上限（{@link Contract#NOTIFY_ISLAND_TITLE_MAX}）时截断并加省略号，
 * 保持岛上一行可读（没有正文行）。
 */
private fun islandHintTitle(msg: String): String {
    val line = "✅ " + msg.trim()
    val max = Contract.NOTIFY_ISLAND_TITLE_MAX
    return if (line.length <= max) line else line.take(max - 1) + "…"
}

/** 一级标签切换的 M3 fade-through 时长与淡出占比（300ms：先淡出 90ms，再淡入 210ms）。 */
private const val TabTransitionMs = 300
private const val TabExitFraction = 0.3f

private val backPreviewEasing = PathInterpolator(0.1f, 0.1f, 0f, 1f)

/** 退出面（二级页）缩放：100% → 90%。 */
private fun exitScale(p: Float): Float = 1f - 0.1f * backPreviewEasing.getInterpolation(p)

/** 退出面（二级页）透明度：35% 处已降到 0。 */
private fun exitAlpha(p: Float): Float = (1f - p / BackFadeThrough).coerceIn(0f, 1f)

/** 进入面（一级页）的进度：35% 之前恒为 0。 */
private fun enterProgress(p: Float): Float =
    ((p - BackFadeThrough) / (1f - BackFadeThrough)).coerceIn(0f, 1f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun XiaoiApp(prefs: SharedPreferences?, foregroundTick: Int = 0) {
    val pages = Dest.entries
    // 每次回到前台都重新拉一次各页快照：点底栏切页不重建页面，不刷新就会留着旧状态。
    // 当前选中页：底栏点击后立刻生效（官方导航栏示例的 selectedItem 模式）。
    // 状态只在 graphicsLayer / 点击回调里读，避免切页时把整棵子树重组。
    val selected = rememberSaveable { mutableIntStateOf(0) }
    val visited = remember { mutableStateListOf(selected.intValue.coerceIn(0, pages.lastIndex)) }
    val fromPage = remember { mutableIntStateOf(selected.intValue.coerceIn(0, pages.lastIndex)) }
    // 0..1 的 fade-through 进度：0→0.3 只让旧页淡出，0.3→1 新页淡入并 92%→100%。
    val tabProgress = remember { Animatable(1f) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    // 回到前台（foregroundTick++）与页内主动 reload 一起触发各页重新拉取。
    // 页面常驻不重建，不刷新就会一直停在离开前的旧快照。
    val viewReload = reload + foregroundTick
    var confirmRestart by remember { mutableStateOf(false) }
    // 二级页的进退场进度：0 = 完全在位，1 = 完全退出。
    // 用 Animatable 而不是裸 float：手势松手后还要把动画走完（取消回 0、完成到 1），
    // 只有可动画状态能在「手势驱动」与「动画驱动」之间无缝接上。
    // 只在 graphicsLayer 里读 .value，不进重组。
    val backProgress = remember { Animatable(1f) }
    // 全屏表面转场用 M3 的默认时长（300ms）；fastEffectsSpec（150ms）在真机上偏硬。
    val backSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    // 覆盖层是否还挂着、画的是哪一页：退场动画期间 detail 已经是 null，
    // 但覆盖层得把上一帧的页面画完，否则会闪一帧空白。
    var overlayMounted by remember { mutableStateOf(false) }
    var shownDetail by remember { mutableStateOf<Detail?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    // 一级层底栏的实测高度（含系统导航栏 inset）：提示条要抬到它上方，不能盖住底栏。
    var bottomBarHeight by remember { mutableStateOf(0.dp) }

    // 所有反馈统一走超级岛（按用户要求：本项目所有通知都走超级岛，标题带 ✅）。
    // 同一 id 更新同一条岛；停留 IslandHintMs 后收起。只有投递失败（MCP 未开 / 小爱未起 /
    // 没有令牌）才回落 Snackbar，避免错误提示静默丢失。
    val hintJob = remember { mutableStateOf<Job?>(null) }
    val showHint: (String) -> Unit = { raw ->
        val msg = raw.trim()
        if (msg.isNotEmpty()) {
            hintJob.value?.cancel()
            hintJob.value = scope.launch {
                val tok = prefs?.getString(ModelPreferences.TOKEN, "").orEmpty()
                val shown = if (tok.isNotBlank()) {
                    val res = BridgeRepo.island(
                        token = tok,
                        op = ToolCatalog.OP_SHOW,
                        id = FeedbackIslandId,
                        title = islandHintTitle(msg),
                        text = "",
                        style = "focus",
                    )
                    res.error.isEmpty() && res.payload?.get("ok") == true
                } else {
                    false
                }
                if (shown) {
                    // 定时与收起放到 IO 线程：主线程协程挂在 Compose 帧时钟上，应用退后台时
                    // delay 的续体可能迟迟派发不到，岛就一直收不回去。
                    withContext(Dispatchers.IO) {
                        delay(IslandHintMs)
                        BridgeRepo.island(tok, op = ToolCatalog.OP_CLEAR, id = FeedbackIslandId)
                    }
                } else {
                    // 投递失败：先尽力清掉可能残留的旧岛（同 id 幂等；旧提示任务被取消时
                    // 它的 clear 不会执行），再回落 Snackbar。
                    if (tok.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            BridgeRepo.island(tok, op = ToolCatalog.OP_CLEAR, id = FeedbackIslandId)
                        }
                    }
                    snackbar.currentSnackbarData?.dismiss()
                    launch {
                        delay(HintDurationMs)
                        snackbar.currentSnackbarData?.dismiss()
                    }
                    snackbar.showSnackbar(msg, duration = SnackbarDuration.Indefinite)
                }
            }
        }
    }
    // 一级页用官方的可折叠大标题顶栏（expanded 112dp → 滚动后收成 64dp）
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    // 二级页是固定的小顶栏：**不能复用上面那个可折叠 behavior**。
    // 复用会让 64dp 的 small bar 被折叠状态推上去，滚动后整条顶栏（返回箭头/标题/动作）
    // 全部消失，只剩手势返回（真机踩过）。pinned 只负责滚到内容下方时换底色。
    val detailScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    // 预测性返回：手势拖到哪里，二级页就缩到 90% 并淡出（35% 处已全透明），
    // 一级页从 110% 缩回 100%、在同一帧才开始淡入。这就是「上一级页面的预览」，
    // 两层不会同时可见——否则文字会叠在一起。
    PredictiveBackHandler(enabled = detail != null) { events ->
        try {
            events.collect { event -> backProgress.snapTo(event.progress) }
            // 手势完成：先把进度收尾到 1（一级页刚好完全淡入、回到 100%），再卸载覆盖层。
            // 反过来先置 null 会让退场动画丢掉起点，页面会「跳一下」。
            backProgress.animateTo(1f, backSpec)
            detail = null
            overlayMounted = false
        } catch (e: CancellationException) {
            // 手势取消：页面留下，进度回 0，不然会一直「半退出」
            backProgress.animateTo(0f)
            throw e
        }
    }

    // 进入二级页：挂上覆盖层，进度从 1 走到 0（滑入）。
    LaunchedEffect(detail) {
        val target = detail
        if (target != null) {
            shownDetail = target
            overlayMounted = true
            backProgress.animateTo(0f, backSpec)
        }
    }

    // 点返回箭头关闭：与手势返回共用同一套进度动画，观感一致。
    fun closeDetail() {
        if (detail == null) return
        scope.launch {
            backProgress.animateTo(1f, backSpec)
            detail = null
            overlayMounted = false
        }
    }

    // 切页 / 回到一级页时把顶栏恢复成展开态，否则会继承上一页的折叠高度。
    // 用 snapshotFlow 观察选中页而不是把状态当 LaunchedEffect 的 key 读在组合里：
    // 这样切页不会让整页重组，只触发顶栏状态复位。
    //
    // 只在回到一级页（detail == null）时复位：进二级页时顶栏本来就换成了 small TopAppBar，
    // 这一帧再去改 heightOffset 会让 Scaffold 在转场里整树重排（实测那一帧 ~150ms）。
    LaunchedEffect(detail) {
        if (detail == null) {
            scrollBehavior.state.heightOffset = 0f
            scrollBehavior.state.contentOffset = 0f
            snapshotFlow { selected.intValue }.collect {
                scrollBehavior.state.heightOffset = 0f
                scrollBehavior.state.contentOffset = 0f
            }
        } else {
            detailScrollBehavior.state.heightOffset = 0f
            detailScrollBehavior.state.contentOffset = 0f
        }
    }

    // 点底栏：更新选中页并跑一次 300ms 的 fade-through。
    // 页面本身常驻，不重建、不重新请求 MCP；动画只在 draw 阶段改 alpha/scale。
    fun selectPage(index: Int) {
        val target = index.coerceIn(0, pages.lastIndex)
        val current = selected.intValue
        if (target == current) return
        scope.launch {
            // 先把进度归零再改选中态：新页面第一次组合时读到的就是 0，
            // 不会先闪一帧完整页面再跳回透明。
            tabProgress.snapTo(0f)
            fromPage.intValue = current
            selected.intValue = target
            if (!visited.contains(target)) visited.add(target)
            tabProgress.animateTo(1f, tween(durationMillis = TabTransitionMs, easing = LinearEasing))
        }
    }

    // 重启小爱是「会打断用户」的动作（正在进行的语音会话会断），必须先确认再动 su。
    fun restartXiaoai() {
        scope.launch {
            val r = RootShell.restartPackage(ConfigProvider.Scope.DEFAULT_TARGET)
            when {
                r.ok || r.code == 1 -> {
                    // 小爱一死，MCP（跑在小爱进程里）也就断了：立刻刷新一次，
                    // 让主页如实显示「不可达」，而不是留着上一秒的绿条。
                    reload++
                    showHint(
                        if (r.code == 1) "已重启小爱"
                        else "已重启小爱，唤醒后生效",
                    )
                }
                r.code == -1 -> showHint("Root 授权超时：请在授权框点允许")
                r.code == -2 -> showHint(r.output)
                else -> showHint("重启失败：${r.output.take(120)}")
            }
        }
    }

    Scaffold(
        // Scaffold 这里**不出顶栏**：两层各带自己的顶栏（一级在下面的 Column 里，
        // 二级在覆盖层里）。顶栏必须和它所属的那一层一起缩放淡出，
        // 否则会出现「一层的内容已经淡掉、另一层的顶栏还满亮」的错位。
        // 底栏也不放在 Scaffold 里：它属于一级层（见下面的 Column）。
        // 放在这里的话，进二级页时它消失、返回提交那一刻又突然出现，
        // 一级页的可用高度随之变化——真机上就是「返回有突兀的闪回」。
        snackbarHost = {
            // 底栏在页面层里、不在 Scaffold 的 bottomBar 槽，Scaffold 默认会把提示条放在
            // 屏幕最底部（正好压住底栏）。一级页可见时按底栏实测高度把提示条抬到它上方；
            // 二级页没有底栏，提示条留在底部。
            SnackbarHost(
                snackbar,
                modifier = Modifier.padding(
                    bottom = if (detail == null) bottomBarHeight else 0.dp,
                ),
            )
        },
    ) { _ ->
        val toast: (String) -> Unit = showHint

        // 一级页**始终留在树上**：预测性返回要能看见它，所以不能再和二级页共用
        // AnimatedContent 的「二选一」槽位（那会把一级页整个从树上换掉）。
        // 两层关系：一级页在下（永远在），二级页是覆盖在其上的 Surface。
        Box(Modifier.fillMaxSize()) {
            // 一级层 = 自己的顶栏 + 页面容器 + 底栏，**整层一起**缩放淡入。
            // 顶栏放进来才不会被覆盖层单独留在上面（这正是之前的显示冲突之一）。
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 嵌套滚动连接跟着这一层的顶栏走
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .graphicsLayer {
                        // 一级页是规范的「进入面」：110% → 100% 缩放，35% 之后才淡入。
                        // 没有返回手势（覆盖层没挂）时是恒等变换，页面上看不出任何差别。
                        // graphicsLayer 在 Draw 阶段读状态，不进重组。
                        if (overlayMounted) {
                            val e = enterProgress(backProgress.value)
                            alpha = e
                            val s = 1.1f - 0.1f * e
                            scaleX = s
                            scaleY = s
                        } else {
                            alpha = 1f
                            scaleX = 1f
                            scaleY = 1f
                        }
                    },
            ) {
                // 官方大标题模式：标题字号由组件自己按 expanded/collapsed 切换，
                // 不要再往 64dp 的单行顶栏里塞 displaySmall（旧写法溢出了规范）。
                //
                // 标题跟 selected：点底栏那一刻就换，与底栏选中态同帧，
                // 不读动画进度，避免切页导致整个顶栏重组。
                MediumFlexibleTopAppBar(
                    title = {
                        Text(pages[selected.intValue.coerceIn(0, pages.lastIndex)].label)
                    },
                    actions = {
                        // 设置二级页已并入「配置」页，Root 检查是页面底部的一行入口；顶栏只保留重启小爱。
                        IconButton(onClick = { confirmRestart = true }) {
                            // refresh（转圈箭头）意为「重新加载数据」，这个动作是「重启小爱进程」，
                            // 语义要用 restart_alt。数据刷新已经在各页的下拉与自动刷新里。
                            Icon(XiaoiIcons.RestartAlt, contentDescription = "重启超级小爱")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    scrollBehavior = scrollBehavior,
                )
                // 一级页容器：首次访问才组合，之后常驻。切页只动 graphicsLayer
                // （alpha/scale/translationX），既不重组页面、也不重新发起 MCP 请求；
                // 隐藏页整体平移到屏幕外，避免透明层拦截触摸。
                Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                    visited.forEach { page ->
                        key(page) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val cur = selected.intValue
                                        val prev = fromPage.intValue
                                        val p = tabProgress.value
                                        val exiting = page == prev && page != cur && p < 1f
                                        when {
                                            page == cur -> {
                                                val enter = ((p - TabExitFraction) /
                                                    (1f - TabExitFraction)).coerceIn(0f, 1f)
                                                val eased = FastOutSlowInEasing.transform(enter)
                                                alpha = eased
                                                val s = 0.92f + 0.08f * eased
                                                scaleX = s
                                                scaleY = s
                                                translationX = 0f
                                            }
                                            exiting -> {
                                                alpha = (1f - p / TabExitFraction).coerceIn(0f, 1f)
                                                scaleX = 1f
                                                scaleY = 1f
                                                translationX = 0f
                                            }
                                            else -> {
                                                alpha = 0f
                                                scaleX = 1f
                                                scaleY = 1f
                                                translationX = 2f * size.width
                                            }
                                        }
                                    }
                                    .pointerInput(page) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                if (selected.intValue != page) {
                                                    event.changes.forEach { it.consume() }
                                                }
                                            }
                                        }
                                    },
                            ) {
                                val content = Modifier.fillMaxSize()
                                when (pages[page]) {
                                    Dest.Home -> HomeScreen(
                                        prefs = prefs,
                                        reloadKey = viewReload,
                                        modifier = content,
                                        onMessage = toast,
                                    )
                                    Dest.Enhance -> EnhanceScreen(
                                        prefs = prefs,
                                        reloadKey = viewReload,
                                        onOpen = { detail = it },
                                        modifier = content,
                                        onMessage = toast,
                                    )
                                    Dest.About -> AboutScreen(
                                        prefs = prefs,
                                        reloadKey = viewReload,
                                        modifier = content,
                                        onMessage = toast,
                                        onOpenDetail = { detail = it },
                                    )
                                }
                            }
                        }
                    }
                }
                // 底栏也在这一层里：进二级页时跟着淡出，返回时跟着淡入，
                // 一级页的高度自始至终不变（所以提交那一帧不会跳）。
                ShortNavigationBar(
                    modifier = Modifier.onSizeChanged {
                        bottomBarHeight = with(density) { it.height.toDp() }
                    },
                ) {
                    pages.forEachIndexed { index, d ->
                        ShortNavigationBarItem(
                            selected = selected.intValue == index,
                            onClick = { selectPage(index) },
                            icon = { Icon(d.icon, contentDescription = d.label) },
                            label = { Text(d.label) },
                        )
                    }
                }
            }

                // 二级页压在「上面那一层」。底色必须是 surface：二级页自身背景是透明的，
                // 不铺底就会透出下面的一级页（以前用 AnimatedContent 二选一，没这问题）。
                if (overlayMounted) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // 二级页是规范的「退出面」：100% → 90% 缩放 + 淡出到 0。
                                // 全屏表面不做水平位移（位移只属于共享元素转场）。
                                val p = backProgress.value
                                alpha = exitAlpha(p)
                                val s = exitScale(p)
                                scaleX = s
                                scaleY = s
                            },
                    ) {
                        val target = shownDetail
                        if (target != null && (prefs != null || !target.needsConfig)) {
                            // 顶栏 + 内容是一个整体：规范里的「全屏表面」就是指这一整块，
                            // 只有整块一起缩放淡出，才不会有中间那条半透明的接缝。
                            Column(Modifier.fillMaxSize()) {
                                TopAppBar(
                                    title = { Text(target.title) },
                                    navigationIcon = {
                                        IconButton(onClick = { closeDetail() }) {
                                            Icon(XiaoiIcons.ArrowLeft, contentDescription = "返回")
                                        }
                                    },
                                    actions = {
                                        IconButton(onClick = { confirmRestart = true }) {
                                            Icon(XiaoiIcons.RestartAlt, contentDescription = "重启超级小爱")
                                        }
                                    },
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    ),
                                    scrollBehavior = detailScrollBehavior,
                                )
                                DetailContent(
                                    detail = target,
                                    prefs = prefs,
                                    context = context,
                                    reloadKey = viewReload,
                                    modifier = Modifier
                                        .weight(1f)
                                        // 覆盖层铺满全屏，底部安全区得自己让出来
                                        .navigationBarsPadding()
                                        .nestedScroll(detailScrollBehavior.nestedScrollConnection),
                                    onMessage = toast,
                                    onOpenDetail = { detail = it },
                                )
                            }
                        }
                    }
                }
            }
        }

    // 重启小爱的确认框：它会打断正在进行的语音会话，属于「必须先说清楚」的动作。
    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text("重启超级小爱？") },
            text = {
                Text(
                    "会立刻结束 com.miui.voiceassist 的进程：正在进行的语音会话会中断，" +
                        "MCP 也会短暂不可达。下次唤醒小爱时会自动重启并重新加载本模块。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRestart = false
                        restartXiaoai()
                    },
                ) { Text("立即重启") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestart = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DetailContent(
    detail: Detail,
    prefs: SharedPreferences?,
    context: android.content.Context,
    reloadKey: Int,
    modifier: Modifier,
    onMessage: (String) -> Unit,
    onOpenDetail: (Detail) -> Unit,
) {
    // 支持页只有渠道地址和一张内置二维码，不依赖模块配置
    if (detail == Detail.Support) {
        SupportScreen(modifier = modifier, onMessage = onMessage)
        return
    }

    val p = prefs ?: return
    when (detail) {
        // 这个在上面已处理（不需要模块配置）
        Detail.Support -> Unit
        Detail.Model -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModelCard(prefs = p, context = context, onMessage = onMessage, onOpenDetail = onOpenDetail)
        }
        Detail.ModelTest -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModelTestScreen(prefs = p, onMessage = onMessage)
        }
        Detail.Memory -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MemoryCard(prefs = p, reloadKey = reloadKey, onMessage = onMessage)
        }
        Detail.Mcp -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BridgeCard(prefs = p, reloadKey = reloadKey, onMessage = onMessage)
        }
        // 日志页自己管滚动（列表可能很长），所以不套外层 verticalScroll
        Detail.Logs -> LogsScreen(prefs = prefs, modifier = modifier, onMessage = onMessage)
        Detail.Usage -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageCard(prefs = p, reloadKey = reloadKey, onMessage = onMessage)
        }
    }
}
