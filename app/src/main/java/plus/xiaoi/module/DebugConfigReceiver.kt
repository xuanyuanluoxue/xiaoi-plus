/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.config.ModelPreferences
import plus.xiaoi.sdk.kernel.XiaoiCore
import plus.xiaoi.module.ui.BridgeRepo

/**
 * 仅调试用的配置写入通道。
 *
 * 为什么存在：Compose 输入框在自动化环境里拿不到输入连接（mServedView 一直是 null），
 * 无法用 adb 输入文本。为了能在不碰 UI 的情况下验证 hook 链路，提供一个广播入口。
 *
 * 安全边界：只在 debug 构建注册（见 AndroidManifest 的 debug overlay），
 * 正式版不存在。
 *
 * 落点与设置页完全一致：
 * - 通道自身的开关（bridge / token）写 App 侧 prefs——它不经 MCP，否则首次开启无从下手；
 * - 其余字段走 [BridgeRepo.saveConfig]，与界面同一个入口，最终落到小爱侧的 config.json。
 */
class DebugConfigReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? ModuleApplication
        val prefs = app?.preferences
        if (prefs == null) {
            Log.w(TAG, "配置服务未连接，无法写入")
            return
        }

        val enabled = intent.getBooleanExtra("enabled", true)
        val baseUrl = intent.getStringExtra("baseUrl").orEmpty()
        val apiKey = intent.getStringExtra("apiKey").orEmpty()
        val model = intent.getStringExtra("model").orEmpty()
        val marker = intent.getBooleanExtra("marker", false)
        val promptText = intent.getStringExtra("promptText").orEmpty()
        val promptMode = intent.getStringExtra("promptMode") ?: "append"
        val bridge = intent.getBooleanExtra("bridge", false)
        val force = intent.getBooleanExtra("force", false)
        val token = intent.getStringExtra("token").orEmpty()

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (enabled) {
                    val info = context.packageManager.getPackageInfo(
                        plus.xiaoi.module.core.config.ConfigProvider.Scope.DEFAULT_TARGET, 0,
                    )
                    require(XiaoiCore.safeMatches(info.versionName) || force) {
                        "小爱版本 ${info.versionName} 未适配（加 --ez force true 可强制）"
                    }
                }

                // 通道自身的开关：App 侧 prefs，永远能写
                val channelOk = prefs.edit().apply {
                    putBoolean(ModelPreferences.BRIDGE, bridge)
                    if (token.isNotEmpty()) putString(ModelPreferences.TOKEN, token)
                    putLong(ModelPreferences.REV, System.currentTimeMillis())
                }.commit()
                if (!channelOk) {
                    Log.w(TAG, "写入失败：通道开关写不进 prefs")
                    return@launch
                }

                val effToken = if (token.isNotEmpty()) token
                else prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
                val err = BridgeRepo.saveConfig(
                    effToken,
                    mapOf(
                        "enabled" to enabled,
                        "endpoint" to baseUrl,
                        "apiKey" to apiKey,
                        "model" to model,
                        "marker" to marker,
                        "vision" to true,
                        "forceUnsupported" to force,
                        "promptText" to promptText,
                        "promptMode" to promptMode,
                    ),
                )
                val summary = "已写入：enabled=$enabled model=$model marker=$marker " +
                    "prompt=${promptText.length}字 bridge=$bridge token=${effToken.length}位"
                Log.i(TAG, if (err == null) summary else "写入失败：$err")
            } catch (t: Throwable) {
                Log.w(TAG, "写入失败：${t.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "xiaoi+-debug"
    }
}
