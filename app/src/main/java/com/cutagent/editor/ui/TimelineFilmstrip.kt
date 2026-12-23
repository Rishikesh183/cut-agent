package com.cutagent.editor.ui

import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.cutagent.editor.model.*
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

internal data class TileKey(val sourceId: String, val timeUs: Long)
internal data class FilmTile(val key: TileKey, val x: Float, val width: Float, val clipId: String)

// Anchor cells to each clip, so the pictures slide with the material as it is scrubbed.
internal fun filmTiles(places: List<Placement>, sources: Map<String,Source>, startUs: Double,
                       rate: Double, width: Float, tileWidth: Float, trimAnchor: Placement? = null): List<FilmTile> = buildList {
    for (place in places) {
        // Keep the saved grid under a moving grip. The canvas clips partial cells.
        // Re-keying all tiles on every left trim caused a blank strip until release.
        val anchor = trimAnchor?.takeIf { it.clip.id == place.clip.id } ?: place
        val clip = anchor.clip
        val source = sources[clip.sourceId] ?: continue
        val a = TimelineViewport.x(anchor.startUs,startUs,rate)
        val b = TimelineViewport.x(anchor.endUs,startUs,rate)
        if (a >= width || b <= 0) continue
        val first = floor(-a / tileWidth).toInt().coerceAtLeast(0)
        val last = ceil((min(width,b) - a) / tileWidth).toInt()
        for (i in first until last) {
            val x = a + i * tileWidth
            val time = if (source.image) 0L else (clip.inUs +
                ((i + .5) * tileWidth * SECOND / rate * clip.speed).roundToLong()).coerceAtMost(clip.outUs - 1)
            add(FilmTile(TileKey(source.id,time),x,tileWidth,clip.id))
        }
    }
}

internal class FilmstripCache {
    // At most 96 small images. A failed thumbnail never blocks playback or export.
    private val frames = LruCache<TileKey,ImageBitmap>(96)
    private var revision by mutableIntStateOf(0)
    operator fun get(key: TileKey): ImageBitmap? {
        revision
        return frames.get(key)
    }

    suspend fun load(keys: List<TileKey>, sources: Map<String,Source>) {
        val missing = keys.distinct().filter { frames.get(it)==null }.take(64)
        for ((id, cells) in missing.groupBy { it.sourceId }) {
            val source = sources[id] ?: continue
            withContext(Dispatchers.IO) {
                try {
                    if (source.image) {
                        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(source.path))) { decoder,info,_ ->
                            val size = info.size
                            val ratio = min(1.0, 128.0/max(size.width,size.height))
                            decoder.setTargetSize(max(1,(size.width*ratio).roundToInt()),max(1,(size.height*ratio).roundToInt()))
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                        frames.put(cells.first(),image.asImageBitmap())
                    } else {
                        MediaMetadataRetriever().use { reader ->
                            reader.setDataSource(source.path)
                            for (cell in cells) {
                                ensureActive()
                                val picture = reader.getScaledFrameAtTime(cell.timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,128,128)
                                if (picture != null) frames.put(cell,picture.asImageBitmap())
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Keep the plain clip bar for unsupported sources. */ }
            }
            revision++
        }
    }
}

@Composable
internal fun rememberFilmstrip(sources: Map<String,Source>, playing: Boolean, cells: State<List<FilmTile>>): FilmstripCache {
    val cache = remember { FilmstripCache() }
    LaunchedEffect(sources,playing,cells) {
        if (!playing) snapshotFlow { cells.value.map { it.key } }.collectLatest { keys ->
            delay(130)
            cache.load(keys,sources)
        }
    }
    return cache
}
