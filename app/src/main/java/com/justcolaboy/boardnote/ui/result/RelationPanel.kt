package com.justcolaboy.boardnote.ui.result

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.Relation

@Composable
internal fun RelationPanel(
    blocks: List<ContentBlock>, links: List<BoardLink>, selected: String?, adding: Boolean,
    start: String?, busy: Boolean, onAdd: (Boolean) -> Unit, onPick: (String) -> Unit,
    onLocate: (String) -> Unit, onEdit: (LinkAction, BoardLink) -> Unit
) {
    var arrow by rememberSaveable { mutableStateOf(true) }
    var deleting by remember { mutableStateOf<BoardLink?>(null) }
    val byId = blocks.associateBy { it.id }
    val ordered = links.sortedByDescending { it.pending }
    val current = byId[start]
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(adding, selected) { if (adding) state.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (adding) {
                    if (current == null) "选择起点" else "选择终点"
                } else "待核对 " + ordered.count { it.pending } + " 条",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onAdd(!adding) }, enabled = !busy && blocks.size > 1) {
                    Text(if (adding) "取消添加" else "＋ 添加关系")
                }
            }
        }
        if (adding) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(arrow, { arrow = true }, { Text("指向 →") })
                    FilterChip(!arrow, { arrow = false }, { Text("关联 —") })
                }
                current?.let {
                    Text("起点 · " + it.linkLabel(), color = MaterialTheme.colorScheme.primary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("点原图框或下方内容块选择。", style = MaterialTheme.typography.bodySmall)
                val end = byId[selected]
                if (current != null && end != null && current.id != end.id) {
                    val link = BoardLink(current.id, Relation(end.id, if (arrow) "arrow" else "link"))
                    val duplicate = links.any { it.matches(link) }
                    Text("终点 · " + end.linkLabel(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Button(onClick = { onEdit(LinkAction.ADD, link) }, enabled = !busy && !duplicate,
                        modifier = Modifier.fillMaxWidth()) { Text(if (duplicate) "关系已存在" else "保存关系") }
                }
            }
            items(blocks, key = { it.id }) { block ->
                Surface(onClick = { onPick(block.id) }, enabled = !busy, shape = MaterialTheme.shapes.medium,
                    color = if (block.id == selected || block.id == start) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface) {
                    Text(block.order.toString() + "  " + block.linkLabel(), Modifier.fillMaxWidth().padding(14.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            if (links.isEmpty()) item {
                Text(if (blocks.size < 2) "至少需要两个内容块才能添加关系。" else "暂无关系。可以手动连接两个内容块。",
                    Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(ordered) { link ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(when {
                            link.pending -> "待核对 · 虚线"
                            link.edge.status == "manual" -> "手动添加"
                            else -> "已确认"
                        }, color = if (link.pending) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge)
                        for (id in listOf(link.from, link.edge.to)) {
                            val block = byId.getValue(id)
                            TextButton(onClick = { onLocate(id) }, modifier = Modifier.fillMaxWidth()) {
                                val prefix = if (id == link.from) "起点" else if (link.edge.type == "arrow") "→ 指向" else "— 关联"
                                Text(prefix + "  " + block.linkLabel(), Modifier.fillMaxWidth(), maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { deleting = link }, enabled = !busy) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                            if (link.edge.type == "arrow") TextButton(enabled = !busy &&
                                links.none { it.from == link.edge.to && it.edge.to == link.from },
                                onClick = { onEdit(LinkAction.REVERSE, link) }) { Text("反向") }
                            if (link.pending) FilledTonalButton(onClick = { onEdit(LinkAction.CONFIRM, link) },
                                enabled = !busy) { Text("确认") }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { link ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这条关系？") },
            text = { Text("两端的文字和原图都会保留。") },
            confirmButton = { TextButton(onClick = { deleting = null; onEdit(LinkAction.DELETE, link) }) { Text("确认删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}