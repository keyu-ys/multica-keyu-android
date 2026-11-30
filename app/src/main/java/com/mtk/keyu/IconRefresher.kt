package com.mtk.keyu

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * 桌面图标缓存自动刷新器（做法 A）：
 * - 桌面入口采用两个 <activity-alias>（LauncherA / LauncherB）。
 * - 每次更换 App Logo 时递增 ICON_REVISION，应用退到后台时静默切换到另一个入口别名，
 *   让小米/华为等系统桌面立刻丢弃旧图标缓存并展示新 Logo。
 * - 先启用新别名再禁用旧别名，保证任何时刻都至少有一个有效桌面入口。
 */
object IconRefresher {
    /** 换新 Logo 时递增（偶数启用 LauncherA，奇数启用 LauncherB）。 */
    const val ICON_REVISION = 2

    // 桌面入口沿用早期版本的组件名：改名会让已安装用户更新后桌面图标消失
    private const val ALIAS_A = "cn.sjzn.multicafloat.LauncherA"
    private const val ALIAS_B = "cn.sjzn.multicafloat.LauncherB"

    fun applyIfNeeded(ctx: Context) {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val applied = prefs.getInt("applied_icon_rev", -1)
        val useA = ICON_REVISION % 2 == 0
        val targetName = if (useA) ALIAS_A else ALIAS_B
        val otherName = if (useA) ALIAS_B else ALIAS_A

        val pm = ctx.packageManager
        val target = ComponentName(ctx.packageName, targetName)
        val other = ComponentName(ctx.packageName, otherName)

        val targetState = pm.getComponentEnabledSetting(target)
        val otherState = pm.getComponentEnabledSetting(other)
        val alreadyTargetEnabled = targetState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (targetState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && targetName == ALIAS_A)
        val alreadyOtherDisabled = otherState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            (otherState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && otherName == ALIAS_B)

        if (applied == ICON_REVISION && alreadyTargetEnabled && alreadyOtherDisabled) return

        runCatching {
            if (!alreadyTargetEnabled) {
                pm.setComponentEnabledSetting(
                    target,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            if (!alreadyOtherDisabled) {
                pm.setComponentEnabledSetting(
                    other,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            prefs.edit().putInt("applied_icon_rev", ICON_REVISION).apply()
        }
    }
}
