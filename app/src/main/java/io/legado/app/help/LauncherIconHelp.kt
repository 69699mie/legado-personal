package io.legado.app.help

import android.content.ComponentName
import android.content.pm.PackageManager
import io.legado.app.ui.main.Launcher0
import io.legado.app.ui.main.Launcher1
import io.legado.app.ui.main.Launcher2
import io.legado.app.ui.main.Launcher3
import io.legado.app.ui.main.Launcher4
import io.legado.app.ui.main.Launcher5
import io.legado.app.ui.main.Launcher6
import io.legado.app.ui.main.LauncherW
import io.legado.app.ui.main.MainActivity
import splitties.init.appCtx

/**
 * 桌面入口统一到 Launcher4。
 *
 * 注意：清单里 Launcher4 已默认启用，MainActivity 不再挂 LAUNCHER 过滤器，
 * 所以全新安装时这里什么都不用做（状态一致直接返回）。
 *
 * 绝不能再禁用 MainActivity：它曾经被禁用，导致 AudioPlayService / SharedReceiverActivity
 * 里 Intent(ctx, MainActivity) 拉不起前台；更关键的是首启时禁用正在前台的组件，
 * 系统会 Force finishing 当前 Activity，表现为「刚装好第一次打开闪退一下」。
 */
object LauncherIconHelp {
    private val packageManager: PackageManager = appCtx.packageManager

    private val mainActivityComponent: ComponentName
        get() = ComponentName(appCtx, MainActivity::class.java.name)

    private val targetComponent: ComponentName
        get() = ComponentName(appCtx, Launcher4::class.java.name)

    private val legacyAliasComponents: List<ComponentName>
        get() = listOf(
            ComponentName(appCtx, LauncherW::class.java.name),
            ComponentName(appCtx, Launcher0::class.java.name),
            ComponentName(appCtx, Launcher1::class.java.name),
            ComponentName(appCtx, Launcher2::class.java.name),
            ComponentName(appCtx, Launcher3::class.java.name),
            ComponentName(appCtx, Launcher5::class.java.name),
            ComponentName(appCtx, Launcher6::class.java.name)
        )

    private fun isEnabled(component: ComponentName, defaultEnabled: Boolean): Boolean {
        return when (packageManager.getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> defaultEnabled
        }
    }

    private fun setEnabled(component: ComponentName, enabled: Boolean) {
        packageManager.setComponentEnabledSetting(
            component,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    @Suppress("UNUSED_PARAMETER")
    fun changeIcon(icon: String? = null) {
        // 已经是目标态就什么都不做，避免无谓的 PACKAGE_CHANGED
        val alreadyTarget = isEnabled(targetComponent, true) &&
            isEnabled(mainActivityComponent, true) &&
            legacyAliasComponents.none { isEnabled(it, false) }
        if (alreadyTarget) return

        try {
            // 1. 启用 Launcher4
            setEnabled(targetComponent, true)
            // 2. 保证 MainActivity 可用（不再禁用，服务拉前台依赖它）
            setEnabled(mainActivityComponent, true)
            // 3. 禁用其余历史图标别名
            legacyAliasComponents.forEach { setEnabled(it, false) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
