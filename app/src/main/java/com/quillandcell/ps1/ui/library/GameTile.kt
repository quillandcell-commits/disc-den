package com.quillandcell.ps1.ui.library

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.ps1.data.LibraryRepository
import com.quillandcell.ps1.data.db.GameWithDiscs
import com.quillandcell.ps1.domain.Playtime
import com.quillandcell.ps1.ui.common.Pad
import com.quillandcell.ps1.ui.common.focusOutline
import com.quillandcell.ps1.ui.common.onControllerButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Den family colours (same as the home screen and the app icon).
private val DenNavy = Color(0xFF171A42)
private val DenIndigo = Color(0xFF2A2F66)
private val DenGold = Color(0xFFE9A531)

/** Grid tile: cover art (or the generated tile), title and play time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameTile(g: GameWithDiscs, onPlay: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier.focusOutline(12)
            .onControllerButton(Pad.Y, onLongPress)   // Y = Game options, the controller's long-press
            .combinedClickable(onClick = onPlay, onClickLabel = "Play", onLongClick = onLongPress, onLongClickLabel = "Game options"),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))) {
                CoverBox(g, Modifier.fillMaxSize())
                if (g.game.discCount > 1) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    ) {
                        Text("${g.game.discCount} discs", color = Color.White, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (g.game.favorite) {
                    Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = Color(0xFFFFC94D),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(g.game.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val played = Playtime.format(g.game.playTimeSec)
                if (played.isNotEmpty()) Text(played, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** List row: small cover, title, system / format, last played. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameRow(g: GameWithDiscs, onPlay: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth().focusOutline(12)
            .onControllerButton(Pad.Y, onLongPress)
            .combinedClickable(onClick = onPlay, onClickLabel = "Play", onLongClick = onLongPress, onLongClickLabel = "Game options"),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverBox(g, Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)), compact = true)
            Column(Modifier.weight(1f)) {
                Text(g.game.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(systemLine(g), maxLines = 1, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(lastPlayedLine(g), maxLines = 1, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (g.game.favorite) Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = Color(0xFFFFC94D))
        }
    }
}

/** "PS1 · CHD · 2 discs" */
fun systemLine(g: GameWithDiscs): String = buildList {
    add("PS1")
    g.orderedDiscs.firstOrNull()?.format?.let { add(if (it == "SEVEN_ZIP") "7Z" else it) }
    if (g.game.discCount > 1) add("${g.game.discCount} discs")
}.joinToString(" · ")

fun lastPlayedLine(g: GameWithDiscs): String {
    val last = g.game.lastPlayedAt ?: return "Not played yet"
    val ago = if (System.currentTimeMillis() - last < 60_000) "just now"
        else DateUtils.getRelativeTimeSpanString(last).toString().replaceFirstChar { it.lowercase() }
    val time = Playtime.format(g.game.playTimeSec)
    return "Played $ago" + if (time.isNotEmpty()) " · $time" else ""
}

/** The game's cover image, or a generated tile in the Den colours with the title on it. */
@Composable
fun CoverBox(g: GameWithDiscs, modifier: Modifier = Modifier, compact: Boolean = false) {
    val cover = rememberCover(g.game.coverPath)
    Box(modifier) {
        if (cover != null) {
            Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            PlaceholderTile(g.game.title, compact, Modifier.fillMaxSize())
        }
    }
}

@Composable
fun PlaceholderTile(title: String, compact: Boolean, modifier: Modifier = Modifier) {
    // A small, title-seeded shift so neighbouring tiles differ, always within the Den palette.
    val seed = (title.lowercase().hashCode() and 0x7fffffff)
    val shift = (seed % 7) / 7f
    val top = lerp(DenIndigo, Color(0xFF3B4A8C), shift)
    Box(modifier.background(Brush.verticalGradient(listOf(top, DenNavy)))) {
        // Faint disc behind the title, and the gold "lit window" stripe of the Den icon.
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.78f, size.height * 0.24f)
            val r = size.minDimension * 0.42f
            drawCircle(Color.White.copy(alpha = 0.06f), radius = r, center = c)
            drawCircle(Color.White.copy(alpha = 0.10f), radius = r * 0.62f, center = c, style = Stroke(width = r * 0.04f))
            drawCircle(DenGold.copy(alpha = 0.55f), radius = r * 0.14f, center = c)
            val h = size.height * 0.035f
            drawRect(DenGold, topLeft = Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
        }
        if (compact) {
            Text(initials(title), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.Center))
        } else {
            Text(
                cleanTitle(title), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 20.sp,
                maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            )
            Text("PS1", color = DenGold, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp))
        }
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
)

/** "Starlight Saga (USA) [b]" -> "Starlight Saga" for the generated tile (the full name stays below it). */
private fun cleanTitle(title: String) = title.replace(Regex("""\(.*?\)|\[.*?]"""), " ").replace(Regex("""\s{2,}"""), " ").trim().ifEmpty { title }

/** Decodes a cover image off the main thread (small, already downscaled). */
@Composable
fun rememberCover(path: String?): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = path?.takeIf { it != LibraryRepository.NO_COVER }?.let { p ->
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(p)?.asImageBitmap() }
        }
    }
    return bmp
}

private fun initials(title: String): String {
    val words = title.replace(Regex("""\(.*?\)|\[.*?]"""), " ")
        .split(Regex("""[\s:\-_]+""")).filter { it.isNotBlank() && it[0].isLetterOrDigit() }
    return words.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
}
