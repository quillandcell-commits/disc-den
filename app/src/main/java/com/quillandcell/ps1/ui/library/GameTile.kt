package com.quillandcell.ps1.ui.library

import com.quillandcell.ps1.ui.common.Pad
import com.quillandcell.ps1.ui.common.onControllerButton
import com.quillandcell.ps1.ui.common.focusOutline
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.quillandcell.ps1.domain.Playtime
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.ps1.data.db.GameWithDiscs

/**
 * Library tile. No scraped box art (copyright): a generated, title-seeded cover instead.
 * User-chosen cover images can slot into [GameEntity.coverPath] later.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameTile(g: GameWithDiscs, onPlay: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val title = g.game.title
    val hue = ((title.lowercase().hashCode() and 0x7fffffff) % 360).toFloat()
    val top = Color.hsv(hue, 0.55f, 0.55f)
    val bottom = Color.hsv((hue + 40f) % 360f, 0.65f, 0.28f)
    Card(
        modifier.focusOutline(12)
            .onControllerButton(Pad.Y, onLongPress)   // Y = Game options, the controller's long-press
            .combinedClickable(onClick = onPlay, onClickLabel = "Play", onLongClick = onLongPress, onLongClickLabel = "Game options"),
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(Brush.verticalGradient(listOf(top, bottom))),
            ) {
                val cover = rememberCover(g.game.coverPath)
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else Text(
                    initials(title),
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 40.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.Center),
                )
                if (g.game.discCount > 1) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    ) {
                        Text("${g.game.discCount} discs", color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (g.game.favorite) {
                    Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = Color(0xFFFFC94D),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
                Text(
                    g.orderedDiscs.firstOrNull()?.format?.lowercase()?.let { ".$it" } ?: "",
                    color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                )
            }
            Column(Modifier.padding(10.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val played = Playtime.format(g.game.playTimeSec)
                if (played.isNotEmpty()) Text(played, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Decodes a user cover image off the main thread (small, already downscaled on import). */
@Composable
fun rememberCover(path: String?): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = path?.let { p -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(p)?.asImageBitmap() } }
    }
    return bmp
}

private fun initials(title: String): String {
    val words = title.replace(Regex("""\(.*?\)|\[.*?]"""), " ")
        .split(Regex("""[\s:\-_]+""")).filter { it.isNotBlank() && it[0].isLetterOrDigit() }
    return words.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
}
