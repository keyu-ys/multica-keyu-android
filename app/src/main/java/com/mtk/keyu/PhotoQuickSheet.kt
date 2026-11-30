package com.mtk.keyu

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 相册读取权限策略（顺其自然、绝不反复打扰）：
 * - 首次点「+」顺势申请一次；之后无论结果如何都不再自动弹系统框；
 * - 拒绝 → 只显示「拍照 / 相册」，相册走系统图片选择器（本身不需要权限）；
 * - Android 14+ 只授权了部分照片 → 只展示被允许的那几张，末尾一个「更多」由用户主动点开系统选择。
 */
private enum class PhotoAccess { FULL, PARTIAL, NONE }

private fun readPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun photoAccess(ctx: Context): PhotoAccess {
    fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 && has(Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.FULL
        Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.PARTIAL
        Build.VERSION.SDK_INT < 33 && has(Manifest.permission.READ_EXTERNAL_STORAGE) -> PhotoAccess.FULL
        else -> PhotoAccess.NONE
    }
}

private fun queryRecentImages(ctx: Context, limit: Int = 40): List<Uri> {
    val uris = mutableListOf<Uri>()
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    runCatching {
        ctx.contentResolver.query(
            collection,
            arrayOf(MediaStore.Images.Media._ID),
            null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (c.moveToNext() && uris.size < limit) {
                uris += ContentUris.withAppendedId(collection, c.getLong(idCol))
            }
        }
    }
    return uris
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoQuickSheet(
    maxCount: Int,
    onDone: (List<Uri>) -> Unit,
    onCamera: () -> Unit,
    onAlbum: () -> Unit,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var access by remember { mutableStateOf(photoAccess(ctx)) }
    var recent by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val picked = remember { mutableStateListOf<Uri>() }
    var loadTick by remember { mutableIntStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = photoAccess(ctx)
        loadTick++
    }
    LaunchedEffect(Unit) {
        if (access == PhotoAccess.NONE && !prefs.getBoolean("photo_perm_asked", false)) {
            prefs.edit().putBoolean("photo_perm_asked", true).apply()
            permLauncher.launch(readPermissions())
        }
    }
    LaunchedEffect(access, loadTick) {
        recent = if (access == PhotoAccess.NONE) emptyList() else withContext(Dispatchers.IO) { queryRecentImages(ctx) }
    }

    ModalBottomSheet(
        onDismissRequest = { onDone(picked.toList()) },
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x33000000),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9)))
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
            if (recent.isNotEmpty() || access == PhotoAccess.PARTIAL) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("最近照片", fontSize = 13.sp, color = Brand.Muted, modifier = Modifier.weight(1f))
                    if (picked.isNotEmpty()) {
                        Text(
                            "完成（${picked.size}）",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                view.tickHaptic()
                                onDone(picked.toList())
                            }.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
                LazyRow(
                    Modifier.fillMaxWidth().claimHorizontalGestures(enabled = true),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(recent, key = { it.toString() }) { uri ->
                        val order = picked.indexOf(uri)
                        RecentThumb(uri, order) {
                            view.tickHaptic()
                            when {
                                order >= 0 -> picked.remove(uri)
                                picked.size >= maxCount -> AppState.showToast("最多再选 $maxCount 张", MicroToastIcon.INFO)
                                else -> picked.add(uri)
                            }
                        }
                    }
                    if (access == PhotoAccess.PARTIAL) {
                        item(key = "more") {
                            Box(
                                Modifier.size(80.dp).clip(RoundedCornerShape(12.dp)).background(Brand.Surface)
                                    .clickable { permLauncher.launch(readPermissions()) },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    AppIcons.ImagePlus(Brand.InkSoft, 20.dp)
                                    Spacer(Modifier.height(4.dp))
                                    Text("更多", fontSize = 11.5.sp, color = Brand.InkSoft)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                QuickEntry("拍照", { AppIcons.Camera(Brand.InkSoft, 21.dp) }) { view.tickHaptic(); onDone(picked.toList()); onCamera() }
                QuickEntry("相册", { AppIcons.ImageFrame(Brand.InkSoft, 21.dp) }) { view.tickHaptic(); onDone(picked.toList()); onAlbum() }
            }
        }
    }
}

@Composable
private fun QuickEntry(label: String, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Brand.Surface), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 12.sp, color = Brand.InkSoft)
    }
}

@Composable
private fun RecentThumb(uri: Uri, order: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var bmp by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        bmp = withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.loadThumbnail(uri, Size(240, 240), null).asImageBitmap() }.getOrNull()
        }
    }
    val selected = order >= 0
    Box(
        Modifier
            .size(80.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brand.Surface)
            .then(if (selected) Modifier.border(2.dp, Brand.Navy, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onClick)
    ) {
        bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(5.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (selected) Brand.Navy else Color(0x33000000))
                .border(1.4.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Text("${order + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}
