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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import plus.xiaoi.module.RootShell
import plus.xiaoi.module.core.config.ConfigProvider
import plus.xiaoi.module.ui.AboutScreen
import plus.xiaoi.module.ui.BridgeCard
import plus.xiaoi.module.ui.Dest
import plus.xiaoi.module.ui.Detail
import plus.xiaoi.module.ui.EnhanceScreen
import plus.xiaoi.module.ui.HomeScreen
import plus.xiaoi.module.ui.IslandTestScreen
import plus.xiaoi.module.ui.LogsScreen
import plus.xiaoi.module.ui.MemoryCard
import plus.xiaoi.module.ui.ModelCard
import plus.xiaoi.module.ui.ModelTestScreen
import plus.xiaoi.module.ui.SettingsScreen
import plus.xiaoi.module.ui.SupportScreen
import plus.xiaoi.module.ui.UsageCard
import plus.xiaoi.module.ui.XiaoiIcons
import plus.xiaoi.module.ui.theme.XiaoiTheme

/**
 * 设置页外壳。
 *
 * 两层结构：
 * - 一级：三个标签页（主页 / 增强 / 关于），**可左右滑动**，底栏是 M3 Expressive
 *   的 `ShortNavigationBar`；滑动与点按共用同一个 `PagerState`
 * - 二级：从行卡片点进去的详情页（模型参数 / 记忆 / MCP / 日志），顶栏带返回箭头，
 *   底部不放导航栏——用户是进来改一件事的
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XiaoiTheme {
                // 模块配置读不到也照样进主界面：主页会显示「不可运行 + 原因」，
                // 其余页面（版本、适配列表）仍可查看。
                XiaoiApp((application as ModuleApplication).preferences)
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
private fun XiaoiApp(prefs: SharedPreferences?) {
    val pages = Dest.entries
    val pagerState = rememberPagerState(pageCount = { pages.size })
    var detail by remember { mutableStateOf<Detail?>(null) }
    var reload by remember { mutableIntStateOf(0) }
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
    // 用 settledPage 而不是 currentPage：currentPage 在拖拽过 50% 那一刻就变，
    // 此时改 heightOffset 会与手指拖拽同帧竞争，整棵树每帧重新布局（实测 p95 125ms）。
    //
    // 只在回到一级页（detail == null）时复位：进二级页时顶栏本来就换成了 small TopAppBar，
    // 这一帧再去改 heightOffset 会让 Scaffold 在转场里整树重排（实测那一帧 ~150ms）。
    LaunchedEffect(pagerState.settledPage, detail) {
        if (detail == null) {
            scrollBehavior.state.heightOffset = 0f
            scrollBehavior.state.contentOffset = 0f
        } else {
            // 新开的二级页从「未滚动」状态开始，否则会带着上次的底色
            detailScrollBehavior.state.heightOffset = 0f
            detailScrollBehavior.state.contentOffset = 0f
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
                    snackbar.showSnackbar(
                        if (r.code == 1) "已重启超级小爱（它有常驻服务，进程已自动拉起）"
                        else "已重启超级小爱，下次唤醒会重新加载模块",
                    )
                }
                r.code == -1 -> snackbar.showSnackbar("等待 root 授权超时：请在授权框里点「允许」")
                r.code == -2 -> snackbar.showSnackbar(r.output)
                else -> snackbar.showSnackbar("重启失败：${r.output.take(120)}")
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
        snackbarHost = { SnackbarHost(snackbar) },
    ) { _ ->
        val toast: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }

        // 一级页**始终留在树上**：预测性返回要能看见它，所以不能再和二级页共用
        // AnimatedContent 的「二选一」槽位（那会把一级页整个从树上换掉）。
        // 两层关系：一级页在下（永远在），二级页是覆盖在其上的 Surface。
        Box(Modifier.fillMaxSize()) {
            // 一级层 = 自己的顶栏 + 分页，**整层一起**缩放淡入。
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
                // 标题跟 targetPage：点底栏那一刻就换。
                // settledPage 要等「滑动真的停在目标页」才更新，点按大约是 300–400ms 之后，
                // 真机上就是「标题慢半拍」；滑动时 targetPage 在确定去哪页的那一帧变，
                // 与底栏选中态（currentPage）同帧，不会一前一后。
                val titlePage = pagerState.targetPage.coerceIn(0, pages.lastIndex)
                MediumFlexibleTopAppBar(
                    title = { Text(pages[titlePage].label) },
                    actions = {
                        IconButton(onClick = { detail = Detail.Settings }) {
                            Icon(Icons.Filled.Settings, contentDescription = "设置")
                        }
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
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(0.dp),
                    // 预组装相邻页：默认只组装当前页，翻页时在滑动中途现场 compose，
                    // 快速甩动时这一帧要 100ms+（实测 p95 125ms）。代价是三页常驻内存。
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize().weight(1f),
                ) { page ->
                val content = Modifier
                when (pages[page]) {
                        Dest.Home -> HomeScreen(
                            prefs = prefs,
                            reloadKey = reload,
                            onOpenEnhance = {
                                scope.launch {
                                    pagerState.animateScrollToPage(pages.indexOf(Dest.Enhance))
                                }
                            },
                            modifier = content,
                            onMessage = toast,
                        )
                        Dest.Enhance -> EnhanceScreen(
                            prefs = prefs,
                            reloadKey = reload,
                            onOpen = { detail = it },
                            modifier = content,
                            onMessage = toast,
                        )
                        Dest.About -> AboutScreen(
                            prefs = prefs,
                            reloadKey = reload,
                            modifier = content,
                            onMessage = toast,
                            onOpenDetail = { detail = it },
                        )
                    }
                }
                // 底栏也在这一层里：进二级页时跟着淡出，返回时跟着淡入，
                // 一级页的高度自始至终不变（所以提交那一帧不会跳）。
                ShortNavigationBar {
                    pages.forEachIndexed { index, d ->
                        ShortNavigationBarItem(
                            selected = pagerState.currentPage == index,
                            onClick = {
                                scope.launch {
                                    // 点底栏与滑动共用同一个 state：两边永远同步
                                    pagerState.animateScrollToPage(index)
                                }
                            },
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
                                            Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                                        }
                                    },
                                    actions = {
                                        IconButton(onClick = { detail = Detail.Settings }) {
                                            Icon(Icons.Filled.Settings, contentDescription = "设置")
                                        }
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
                                    reloadKey = reload,
                                    modifier = Modifier
                                        .weight(1f)
                                        // 覆盖层铺满全屏，底部安全区得自己让出来
                                        .navigationBarsPadding()
                                        .nestedScroll(detailScrollBehavior.nestedScrollConnection),
                                    onMessage = toast,
                                    onRequestRestart = { confirmRestart = true },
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
    onRequestRestart: () -> Unit,
) {
    // 设置页自己管滚动（内部已有 verticalScroll），外层不能再套一层——
    // 两层 verticalScroll 会让内层量到无限高度，直接抛 IllegalStateException。
    if (detail == Detail.Settings) {
        SettingsScreen(
            prefs = prefs,
            modifier = modifier,
            onMessage = onMessage,
            onRequestRestart = onRequestRestart,
        )
        return
    }

    // 支持页只有渠道地址和一张内置二维码，同样不依赖模块配置
    if (detail == Detail.Support) {
        SupportScreen(modifier = modifier, onMessage = onMessage)
        return
    }

    val p = prefs ?: return
    when (detail) {
        // 这两个在上面已处理（都不需要模块配置）
        Detail.Settings -> Unit
        Detail.Support -> Unit
        Detail.Model -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModelCard(prefs = p, context = context, onMessage = onMessage)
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
        Detail.IslandTest -> Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IslandTestScreen(prefs = p, onMessage = onMessage)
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
