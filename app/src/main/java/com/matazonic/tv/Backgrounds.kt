package com.matazonic.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Your own background picture, per profile, kept as a resized copy in the app's own storage. */
object CustomBg {
    /** File shown behind the app, or null for the theme's own background. Changes redraw the app. */
    var file by mutableStateOf<File?>(null)
        private set
    var version by mutableStateOf(0)
        private set

    fun load(prefs: Prefs) {
        file = prefs.customBg.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    }

    /** Copies a picture in, shrunk to fit a 1080p screen. Returns an error message, or null when it worked. */
    fun set(ctx: Context, prefs: Prefs, open: () -> InputStream?): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return "Couldn't open that picture"
        if (bounds.outWidth <= 0) return "That file isn't a picture Matazonic can read"
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1920 || bounds.outHeight / (sample * 2) >= 1080) sample *= 2
        val bmp = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return "Couldn't read that picture"
        val out = File(ctx.filesDir, "bg_${prefs.profileId}_${System.currentTimeMillis()}.jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        file?.takeIf { it != out }?.delete()
        prefs.customBg = out.absolutePath
        file = out; version++
        return null
    }

    fun clear(prefs: Prefs) {
        file?.delete()
        prefs.customBg = ""
        file = null; version++
    }
}

private data class Picture(val uri: Uri, val folder: String)

private fun pictures(ctx: Context): List<Picture> {
    val out = mutableListOf<Picture>()
    val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(ctx).toList() else listOf("external")
    for (v in volumes) {
        val base = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(v) else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        runCatching {
            ctx.contentResolver.query(
                base, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                null, null, "${MediaStore.Images.Media.DATE_MODIFIED} DESC",
            )?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val bucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext()) out += Picture(android.content.ContentUris.withAppendedId(base, c.getLong(id)), c.getString(bucket) ?: "Pictures")
            }
        }
    }
    return out
}

private val readPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

/** Choose a folder on this TV (or a USB stick), then a picture in it. */
@Composable
fun BackgroundPicker(prefs: Prefs, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, readPermission) == PackageManager.PERMISSION_GRANTED) }
    var all by remember { mutableStateOf<List<Picture>?>(null) }
    var folder by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val first = remember { FocusRequester() }
    LaunchedEffect(allowed) { if (allowed) all = withContext(Dispatchers.IO) { pictures(ctx) } }

    Dialog(onDismissRequest = { if (folder != null) folder = null else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(900.dp).background(Bg, RoundedCornerShape(20.dp)).border(2.dp, PanelHi, RoundedCornerShape(20.dp)).padding(28.dp)) {
            Text(folder ?: "Choose a folder", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                when {
                    !allowed -> "Matazonic needs permission to see the pictures on this TV."
                    folder == null -> "Pictures on this TV and any USB stick, by folder. To send one from your phone instead, open the web remote and choose Background."
                    else -> "Pick a picture. Back returns to the folders."
                },
                color = Muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(16.dp))
            val list = all
            when {
                !allowed -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Allow", focusRequester = first) { ask.launch(readPermission) }
                    Pill("Cancel", onClick = onDismiss)
                }
                list == null -> Text("Looking for pictures…", color = Muted, fontSize = 18.sp)
                list.isEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("No pictures found on this TV.", color = Muted, fontSize = 18.sp, modifier = Modifier.padding(end = 12.dp))
                    Pill("Close", focusRequester = first, onClick = onDismiss)
                }
                folder == null -> {
                    val folders = list.groupBy { it.folder }.toList().sortedBy { it.first.lowercase() }
                    LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
                        items(folders, key = { it.first }) { (name, pics) ->
                            Focusable({ folder = name }, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), if (name == folders.first().first) first else null, focusScale = 1.02f) {
                                Row(Modifier.padding(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    AsyncImage(pics.first().uri, null, Modifier.width(96.dp).aspectRatio(16f / 9).background(PanelHi, RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.padding(start = 16.dp)) {
                                        Text(name, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${pics.size} picture" + if (pics.size == 1) "" else "s", color = Muted, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    val pics = list.filter { it.folder == folder }
                    LazyVerticalGrid(
                        GridCells.Fixed(4), Modifier.heightIn(max = 480.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(8.dp),
                    ) {
                        items(pics, key = { it.uri.toString() }) { p ->
                            Focusable(
                                {
                                    if (busy) return@Focusable
                                    busy = true
                                    scope.launch {
                                        val err = withContext(Dispatchers.IO) { CustomBg.set(ctx, prefs) { ctx.contentResolver.openInputStream(p.uri) } }
                                        busy = false
                                        onDone(err ?: "Background set")
                                    }
                                },
                                Modifier.fillMaxWidth().aspectRatio(16f / 9), RoundedCornerShape(10.dp), if (p == pics.first()) first else null,
                                focusScale = 1.06f, label = "Picture",
                            ) {
                                AsyncImage(p.uri, null, Modifier.fillMaxWidth().aspectRatio(16f / 9), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(allowed, all, folder) { delay(200); runCatching { first.requestFocus() } }
}
