package com.sxplore.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sxplore.app.proxy.StreamProxy
import com.sxplore.app.util.formatDate
import com.sxplore.app.util.formatSize
import com.sxplore.app.vfs.VfsEntry

@Composable
fun FileTreeScreen(vm: AppViewModel, index: Int) {
    val tab = vm.tabs.getOrNull(index) ?: return
    val rows = remember(tab) { vm.flatten(tab) }
    val ctx = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        // Current folder bar (paste destination)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Folder, null,
                    Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    tab.currentDir,
                    Modifier.weight(1f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tab.selected.isNotEmpty()) {
                    Text(
                        "${tab.selected.size} selected",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    IconButton(onClick = { vm.clearSelection(index) }) {
                        Icon(Icons.Filled.Close, "Clear selection", Modifier.size(16.dp))
                    }
                }
                IconButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("path", vm.currentPathText(index)))
                    vm.snackbar = "Path copied"
                }) {
                    Icon(Icons.Filled.ContentCopy, "Copy path", Modifier.size(18.dp))
                }
                IconButton(onClick = { vm.refreshAll(index) }) {
                    Icon(Icons.Filled.Refresh, "Refresh", Modifier.size(18.dp))
                }
            }
        }

        when {
            !tab.rootLoaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
            tab.rootError != null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Failed to load", color = MaterialTheme.colorScheme.error)
                    Text(
                        tab.rootError ?: "",
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { vm.loadRoot(index) }) { Text("Retry") }
                }
            }
            rows.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Empty folder", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.entry.path }, contentType = { it.entry.isDir }) { row ->
                    val e = row.entry
                    // Hoist state reads + cheap stable params so rows skip
                    // recomposition without deep-equals on the whole tab.
                    val expanded = e.path in tab.expanded
                    val loading = e.path in tab.loading
                    val selected = e.path in tab.selected
                    val kids = if (e.isDir) tab.children[e.path] else null
                    val meta = remember(e.size, kids) { leftMeta(e, kids) }
                    TreeRowItem(
                        row = row,
                        expanded = expanded,
                        loading = loading,
                        selected = selected,
                        meta = meta,
                        density = vm.layoutDensity,
                        onClick = {
                            // Selection is checkbox-only; taps always keep their
                            // normal behavior (expand folders / open files).
                            if (e.isDir) vm.toggleDir(index, e) else vm.openFile(index, e)
                        },
                        onLongClick = {
                            if (e.isDir) vm.dirAction = index to e else vm.fileAction = index to e
                        },
                        onCheck = { vm.toggleSelect(index, e.path) },
                    )
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeRowItem(
    row: TreeRow,
    expanded: Boolean,
    loading: Boolean,
    selected: Boolean,
    meta: String,
    density: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCheck: () -> Unit,
) {
    val e = row.entry
    // Cache per-row computations: MimeTypeMap lookups and date formatting
    // used to run on every (re)composition of every row - the main source
    // of scroll jank.
    val kind = remember(e.name) { StreamProxy.kindOf(e.name) }
    val dateText = remember(e.lastModified) { formatDate(e.lastModified) }

    // Row density: super_compact / compact / normal / spacious.
    // super_compact = single-line ultra dense (~27 rows/screen).
    // compact = two-line squeezed to the minimum (~24 rows/screen).
    val vPad = when (density) { "super_compact" -> 1.dp; "compact" -> 1.dp; "spacious" -> 10.dp; else -> 6.dp }
    val indent = when (density) { "super_compact" -> 12.dp; "compact" -> 12.dp; "spacious" -> 22.dp; else -> 18.dp }
    val iconSize = when (density) { "super_compact" -> 16.dp; "compact" -> 16.dp; "spacious" -> 26.dp; else -> 22.dp }
    val chevronSize = when (density) { "super_compact" -> 14.dp; "compact" -> 14.dp; "spacious" -> 20.dp; else -> 18.dp }
    val nameSize = when (density) { "super_compact" -> 13.sp; "compact" -> 13.sp; "spacious" -> 15.sp; else -> 14.sp }
    val metaSize = when (density) { "super_compact" -> 10.sp; "compact" -> 10.sp; "spacious" -> 12.sp; else -> 11.sp }
    val checkOuter = when (density) { "super_compact" -> 24.dp; "compact" -> 24.dp; "spacious" -> 44.dp; else -> 36.dp }
    val checkInner = when (density) { "super_compact" -> 14.dp; "compact" -> 14.dp; "spacious" -> 20.dp; else -> 18.dp }
    val checkMark = when (density) { "super_compact" -> 11.dp; "compact" -> 11.dp; "spacious" -> 16.dp; else -> 14.dp }
    val singleLine = density == "super_compact"
    // Tight line heights squeeze the two-line compact rows further.
    val nameLine = if (density == "compact") 15.sp else androidx.compose.ui.unit.TextUnit.Unspecified
    val metaLine = if (density == "compact") 12.sp else androidx.compose.ui.unit.TextUnit.Unspecified

    Row(
        Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = (4 + row.depth * indent.value).dp, end = 4.dp, top = vPad, bottom = vPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (e.isDir) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(chevronSize).padding(2.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    Icons.Filled.ChevronRight, null,
                    Modifier.size(chevronSize).rotate(if (expanded) 90f else 0f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Spacer(Modifier.width(chevronSize))
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = when {
                e.isDir -> Icons.Filled.Folder
                kind == "video" -> Icons.Filled.Movie
                kind == "audio" -> Icons.Filled.Audiotrack
                kind == "image" -> Icons.Filled.Image
                else -> Icons.AutoMirrored.Filled.InsertDriveFile
            },
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = if (e.isDir) Color(0xFFE8A33D) else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        if (singleLine) {
            // Single line: name + size/count on the right (no date line).
            Text(
                e.name,
                Modifier.weight(1f),
                fontSize = nameSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                meta,
                fontSize = metaSize,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        } else {
            Column(Modifier.weight(1f)) {
                Text(e.name, fontSize = nameSize, lineHeight = nameLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // Size (files) or child counts (folders) on the left, date on the right.
                    Text(
                        meta,
                        Modifier.weight(1f),
                        fontSize = metaSize,
                        lineHeight = metaLine,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        dateText,
                        fontSize = metaSize,
                        lineHeight = metaLine,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        // Lightweight checkbox: the M3 Checkbox carries animation/ripple
        // machinery that made every row expensive to compose during flings.
        Box(
            Modifier.size(checkOuter).clickable(onClick = onCheck),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(checkInner)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        RoundedCornerShape(4.dp),
                    )
                    .border(
                        1.5.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        RoundedCornerShape(4.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(Icons.Filled.Check, null, Modifier.size(checkMark), tint = Color.White)
                }
            }
        }
    }
}

/**
 * Left side of the subtitle: file size, or folder child counts once the
 * folder's children are cached (no extra network requests for counting).
 */
private fun leftMeta(e: VfsEntry, kids: List<VfsEntry>?): String {
    if (!e.isDir) return formatSize(e.size)
    if (kids == null) return ""
    val nd = kids.count { it.isDir }
    val nf = kids.size - nd
    val dirs = "$nd " + if (nd == 1) "folder" else "folders"
    val files = "$nf " + if (nf == 1) "file" else "files"
    return "$dirs, $files"
}
