package com.mtk.keyu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/** 接收 PackageInstaller 真实安装状态：触发确认弹窗、更新卡片状态、并在悬浮球/通知栏提醒完成。 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        val attId = intent.getStringExtra(Installer.EXTRA_ATT_ID).orEmpty()
        val pkg = intent.getStringExtra(Installer.EXTRA_PKG).orEmpty()
        val label = intent.getStringExtra(Installer.EXTRA_LABEL).orEmpty().ifEmpty { "应用" }
        val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        android.util.Log.i("MFLOAT", "InstallReceiver status=$status att=$attId pkg=$pkg msg=$rawMsg")

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val launched = if (AppState.appInForeground && confirm != null) {
                    runCatching { ctx.startActivity(confirm); true }.getOrDefault(false)
                } else false
                if (attId.startsWith("ota_") && !AppState.appInForeground) {
                    AppState.updateOta {
                        it.copy(phase = AppState.OtaPhase.AVAILABLE, message = "请点击更新确认安装")
                    }
                }
                if (attId.isNotEmpty()) {
                    AppState.updateInstall(attId) {
                        it.copy(
                            phase = AppState.InstallPhase.AWAITING_CONFIRM,
                            confirmIntent = confirm,
                            message = if (launched) "请在系统弹窗中点「安装」确认" else "点击「去确认」弹出系统安装框"
                        )
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val ver = intent.getStringExtra(Installer.EXTRA_VERSION).orEmpty()
                val verCode = intent.getLongExtra(Installer.EXTRA_VERSION_CODE, 0L)
                val prevVer = intent.getStringExtra(Installer.EXTRA_PREV_VERSION).orEmpty()
                val sizeBytes = intent.getLongExtra(Installer.EXTRA_SIZE_BYTES, 0L)
                val autoUpdated = intent.getBooleanExtra(Installer.EXTRA_AUTO_UPDATED, false)
                if (attId.isNotEmpty()) {
                    Installer.deleteCachedApkAsync(ctx.applicationContext, attId)
                    if (!attId.startsWith("ota_") && pkg.isNotEmpty()) {
                        InstalledApkLedger.recordInstalled(
                            ctx = ctx.applicationContext,
                            installKey = attId,
                            pkg = pkg,
                            label = label,
                            versionName = ver,
                            versionCode = verCode,
                            prevVersionName = prevVer,
                            sizeBytes = sizeBytes,
                            autoUpdated = autoUpdated,
                        )
                    } else {
                        AppState.updateInstall(attId) {
                            it.copy(
                                phase = AppState.InstallPhase.INSTALLED,
                                pkg = pkg,
                                label = label,
                                confirmIntent = null,
                                message = ""
                            )
                        }
                        AppState.bumpPackageChange()
                    }
                }
                if (AppState.appInForeground) {
                    AppState.showToast(if (autoUpdated) "$label 已自动更新" else "$label 已安装完成")
                } else {
                    Toast.makeText(ctx, "$label 已安装完成", Toast.LENGTH_SHORT).show()
                }
                if (
                    pkg != ctx.packageName &&
                    AppState.appInForeground &&
                    LocalShellEngine.isPaired(ctx) &&
                    !LocalShellEngine.isReadyCached() &&
                    !LocalShellEngine.rebootHintShownThisProcess
                ) {
                    LocalShellEngine.rebootHintShownThisProcess = true
                    AppState.showToast("安装完成 · 手机重启后可在设置中一步恢复免确认", MicroToastIcon.INFO)
                }
                if (!AppState.appInForeground && pkg.isNotEmpty()) {
                    Notify.ensure(ctx)
                    Notify.installDone(ctx, label, pkg)
                    if (AppState.bubbleRunning.value) {
                        val notice = AppState.CompletionNotice(
                            sessionId = "",
                            agentName = label,
                            summary = "新版本已自动覆盖安装完成，可直接打开验收",
                            hasApk = true,
                            installedPkg = pkg
                        )
                        AppState.completionNotice.value = notice
                        AppState.notifyBubble()
                        FloatPanelOverlay.showCompletion(ctx.applicationContext, notice)
                    }
                }
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                if (attId.isNotEmpty()) {
                    InstalledApkLedger.clearPending(ctx.applicationContext, attId)
                    SelfUpdateReopenStore.clearSync(ctx.applicationContext)
                    AppState.updateInstall(attId) {
                        it.copy(phase = AppState.InstallPhase.ERROR, confirmIntent = null, message = "已取消安装，可点击重试")
                    }
                }
            }

            else -> {
                if (attId.isNotEmpty()) {
                    InstalledApkLedger.clearPending(ctx.applicationContext, attId)
                    SelfUpdateReopenStore.clearSync(ctx.applicationContext)
                }
                val friendly = when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "包签名或版本与已装应用冲突"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "手机存储空间不足"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "安装包与当前设备不兼容"
                    PackageInstaller.STATUS_FAILURE_INVALID -> "安装包已损坏或无效"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "安装被系统策略拦截"
                    else -> rawMsg.ifEmpty { "系统返回错误码 $status" }
                }
                if (attId.isNotEmpty()) {
                    AppState.updateInstall(attId) {
                        it.copy(phase = AppState.InstallPhase.ERROR, confirmIntent = null, message = friendly)
                    }
                }
                Toast.makeText(ctx, "安装未完成：$friendly", Toast.LENGTH_LONG).show()
            }
        }
    }
}
