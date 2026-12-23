package com.matazonic.tv

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A "Matazonic" row on the TV's own home screen (Google TV and Android TV launchers; Fire TV ignores it),
 * showing albums you've played recently. Choosing one opens it in Matazonic.
 */
object TvChannel {
    suspend fun update(ctx: Context, api: Subsonic, albums: List<Album>) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 26 || albums.isEmpty()) return@withContext
        runCatching {
            val helper = PreviewChannelHelper(ctx)
            val sp = ctx.getSharedPreferences("matazonic_channel", Context.MODE_PRIVATE)
            var id = sp.getLong("id", -1L)
            if (id == -1L || runCatching { helper.getPreviewChannel(id) }.getOrNull() == null) {
                val logo = BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_launcher)
                val channel = PreviewChannel.Builder()
                    .setDisplayName("Matazonic")
                    .setDescription("Albums you've played recently")
                    .setAppLinkIntentUri(Uri.parse("matazonic://home"))
                    .setLogo(logo)
                    .build()
                id = helper.publishDefaultChannel(channel)
                sp.edit().putLong("id", id).apply()
            }
            // Replace what's in the row with the latest albums.
            ctx.contentResolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(id), null, null)
            albums.take(12).forEachIndexed { i, a ->
                val p = PreviewProgram.Builder()
                    .setChannelId(id)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_ALBUM)
                    .setTitle(a.name)
                    .setDescription(a.artist)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_1_1)
                    .apply { api.coverUrl(a.coverArt, 300)?.let { setPosterArtUri(Uri.parse(it)) } }
                    .setIntentUri(Uri.parse("matazonic://album/${Uri.encode(a.id)}"))
                    .setWeight(100 - i)
                    .build()
                helper.publishPreviewProgram(p)
            }
        }
    }
}

/** Something to open that came from outside the app (the TV home-screen row). */
object DeepLink {
    var album by mutableStateOf<String?>(null)

    fun handle(uri: Uri?) {
        if (uri?.scheme != "matazonic") return
        if (uri.host == "album") uri.lastPathSegment?.let { album = it }
    }
}
