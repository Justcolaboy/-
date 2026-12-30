package com.justcolaboy.boardnote.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.displayTitle
import com.justcolaboy.boardnote.data.NoteRecord
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun recentNoteList(repository: NoteRepository, refreshKey: String?): State<Result<List<NoteRecord>>?> =
    produceState<Result<List<NoteRecord>>?>(null, repository, refreshKey) {
        value = try {
            Result.success(repository.recentRecognitions())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

@Composable
internal fun EmptyNotes(message: String) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.primary)
            Text("还没有笔记", style = MaterialTheme.typography.titleMedium)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun NoteTile(
    note: NoteRecord, repository: NoteRepository, courseName: String? = null,
    action: @Composable ((String) -> Unit)? = null, flat: Boolean = false, onOpen: () -> Unit
) {
    val context = LocalContext.current
    val thumbnail by produceState<Bitmap?>(null, note.imagePath) {
        value = withContext(Dispatchers.IO) {
            ImageLoader.load(context, repository.imageUri(note), maxSide = 320)?.bitmap
        }
    }
    val result by produceState<ResultDocument?>(null, note) {
        value = try { repository.result(note) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    val title = note.displayTitle(result)
    val modified = remember(note.modified) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(note.modified)) }
    val pending = result?.review?.needsReview ?: 0
    val content: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = if (flat) 4.dp else 12.dp, vertical = if (flat) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val preview = Modifier.size(58.dp).clip(MaterialTheme.shapes.medium)
            val photo = thumbnail
            if (photo != null) {
                Image(photo.asImageBitmap(), null, preview, contentScale = ContentScale.Crop)
            } else {
                Surface(preview, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Description, null) }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val details = listOfNotNull(if (note.pinned) "置顶" else null,
                    if (note.favorite) "收藏" else null, courseName).joinToString(" · ")
                if (details.isNotEmpty()) Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(modified, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
                if (pending > 0 || note.status != "complete") {
                    Text(if (note.status != "complete") "草稿" else "待核对 $pending 项",
                        color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (action != null) action(title)
            else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val tile = Modifier.fillMaxWidth().testTag("note-${note.id}")
    if (flat) Column(tile.clickable(onClick = onOpen)) {
        content()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    } else OutlinedCard(onClick = onOpen, modifier = tile, shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) { content() }
}
