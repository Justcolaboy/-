package com.justcolaboy.boardnote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun CircleScreen(repo: NoteRepository, base: String, initialNote: String? = null, close: () -> Unit) {
    val context = LocalContext.current
    val client = remember(base) { CircleClient(context, base) }
    if (base.isBlank()) {
        Column(Modifier.fillMaxSize()) {
            CircleHeader("学习圈", close)
            Box(Modifier.padding(20.dp)) { CircleEmpty("学习圈服务尚未配置", "配置服务地址后即可加入课程圈。") }
        }
        return
    }
    val scope = rememberCoroutineScope()
    var signed by remember { mutableStateOf(client.signedIn) }
    var selection by remember { mutableStateOf(if (initialNote == null) CircleSelection() else CircleSelection().publish(initialNote)) }
    val circle = selection.circle
    val publishing = selection.page == CirclePage.Publish
    var circles by remember { mutableStateOf(JSONArray()) }
    var posts by remember { mutableStateOf(JSONArray()) }
    var nextOffset by remember { mutableStateOf<Int?>(null) }
    var post by remember { mutableStateOf<JSONObject?>(null) }
    var comments by remember { mutableStateOf(JSONArray()) }
    var comment by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(emptyList<NoteRecord>()) }
    var reading by remember { mutableStateOf<NoteReading?>(null) }
    var loadedId by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var enrollment by remember { mutableStateOf<String?>(null) }
    var enrollmentError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmWithdraw by remember { mutableStateOf(false) }
    var highlight by remember(post) { mutableStateOf<JSONArray?>(null) }

    fun run(onFailure: (() -> Unit)? = null, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (onFailure != null) onFailure()
                else error = "学习圈暂不可用，请检查网络或登录状态后重试。"
            } finally { busy = false }
        }
    }
    suspend fun refresh() {
        if (!signed) return
        val c = circle
        val p = post
        when {
            p != null && c != null -> {
                val result = client.json("/$c/posts/" + p.getString("id") + "/comments").getJSONArray("comments")
                if (selection.circle == c && selection.post == p.optString("id")) comments = result
            }
            c != null -> {
                val page = client.json("/$c/posts")
                if (selection.circle == c && selection.page == CirclePage.Feed) {
                    posts = page.getJSONArray("posts")
                    nextOffset = if (page.isNull("next_offset")) null else page.optInt("next_offset")
                }
            }
            else -> circles = client.json().getJSONArray("circles")
        }
    }
    LaunchedEffect(signed, circle, selection.post, selection.page) {
        if (signed) try { refresh() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "学习圈加载失败，请检查网络或登录状态后重试。" }
    }
    LaunchedEffect(publishing) {
        if (publishing) try { notes = repo.list().filter { it.status == "complete" && it.trashedAt == null } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "笔记列表加载失败，请重新进入分享。" }
    }
    LaunchedEffect(selection.note) {
        reading = null
        loadedId = null
        val id = selection.note ?: return@LaunchedEffect
        try {
            val record = requireNotNull(repo.get(id))
            require(record.status == "complete" && record.trashedAt == null)
            val result = readNote(context, repo, id)
            if (selection.note == id) { reading = result; loadedId = id }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "笔记加载失败，请重新选择。" }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(2500); notice = null } }
    val back: () -> Unit = {
        if (!busy) {
            if (publishing && initialNote != null) close()
            else if (selection.page == CirclePage.List) close()
            else {
                selection = selection.back()
                post = null; comments = JSONArray(); comment = ""; posts = JSONArray()
                nextOffset = null; reading = null; loadedId = null; target = null; error = null
            }
        }
    }
    BackHandler(enabled = busy) { }
    BackHandler(enabled = !busy) { back() }

    enrollment?.let { mode ->
        val joining = mode == "join"
        AlertDialog(onDismissRequest = { if (!busy) { enrollment = null; enrollmentError = null } },
            title = { Text(if (joining) "加入学习圈" else "创建课程圈") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(if (joining) invite else name,
                        { if (joining) invite = it.trim().take(100) else name = it.take(80); enrollmentError = null },
                        singleLine = true, label = { Text(if (joining) "邀请码" else "课程圈名称") })
                    enrollmentError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = {
                Button(enabled = !busy && (if (joining) invite.isNotBlank() else name.isNotBlank()), onClick = {
                    run(onFailure = { enrollmentError = if (joining) "加入失败，请检查邀请码和网络后重试。" else "创建失败，请检查网络后重试。" }) {
                        val result = if (joining) client.json("/join", "POST", JSONObject().put("invite", invite))
                            else client.json("", "POST", JSONObject().put("name", name.trim()))
                        target = result.getString("id")
                        enrollment = null; enrollmentError = null; invite = ""; name = ""
                        notice = if (joining) "已加入学习圈" else "学习圈已创建"
                        try { circles = client.json().getJSONArray("circles") }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "学习圈列表刷新失败，请重试。" }
                    }
                }) { Text(if (joining) "加入" else "创建") }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { enrollment = null; enrollmentError = null }) { Text("取消") } })
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false }, title = { Text("重新注册身份？") },
        text = { Text("当前身份的作者权限无法恢复。请先确认登录凭据已失效。") },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            client.forgetSession(); signed = false; selection = CircleSelection(); post = null
            circles = JSONArray(); posts = JSONArray(); comments = JSONArray(); comment = ""
            target = null; reading = null; loadedId = null; nextOffset = null; confirmReset = false
        }) { Text("重新注册") } }, dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } })
    if (confirmWithdraw) AlertDialog(onDismissRequest = { confirmWithdraw = false }, title = { Text("撤回帖子？") },
        text = { Text("帖子正文、图片和评论将无法再访问。") },
        confirmButton = { TextButton(onClick = {
            confirmWithdraw = false
            run {
                client.json("/" + requireNotNull(circle) + "/posts/" + requireNotNull(post).getString("id"), "DELETE")
                selection = selection.back(); post = null; comments = JSONArray(); comment = ""
            }
        }) { Text("撤回") } }, dismissButton = { TextButton(onClick = { confirmWithdraw = false }) { Text("取消") } })

    val circleName = (0 until circles.length()).map { circles.getJSONObject(it) }
        .firstOrNull { it.optString("id") == circle }?.optString("name") ?: "课程动态"
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        CircleHeader(when {
            publishing -> "分享笔记"
            selection.page == CirclePage.Detail -> "帖子详情"
            circle != null -> circleName
            else -> "我的学习圈"
        }, back) {
            if (signed && selection.page == CirclePage.List) Box {
                IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Filled.MoreVert, "更多") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("重新注册身份") }, onClick = { menu = false; confirmReset = true })
                }
            }
            if (signed && selection.page == CirclePage.Feed) IconButton(enabled = !busy, onClick = { run { refresh() } }) {
                Icon(Icons.Filled.Refresh, "刷新课程动态")
            }
        }
        notice?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.primary) }
        error?.let {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                if (signed) TextButton(enabled = !busy, onClick = { run { refresh() } }) { Text("重试") }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            !signed -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("先设置学习圈昵称", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(nickname, { nickname = it.take(40) }, label = { Text("学习圈昵称") })
                Button(enabled = nickname.isNotBlank() && !busy, onClick = { run { client.register(nickname.trim()); signed = true } }) { Text("创建身份") }
            }
            selection.page == CirclePage.List -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { enrollmentError = null; enrollment = "join" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("加入学习圈") }
                        OutlinedButton(onClick = { enrollmentError = null; enrollment = "create" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("创建课程圈") }
                    }
                }
                if (circles.length() == 0) item { CircleEmpty("还没有学习圈", "输入邀请码加入课程圈，或创建一个新圈。") }
                items((0 until circles.length()).map { circles.getJSONObject(it) }, key = { it.getString("id") }) { c ->
                    CircleCard(c.optString("name"), !c.isNull("invite"), open = {
                        if (!busy) { posts = JSONArray(); selection = selection.feed(c.getString("id")) }
                    }, copy = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("学习圈邀请码", c.optString("invite")))
                        notice = "邀请码已复制"
                    })
                }
            }
            selection.page == CirclePage.Feed -> {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (posts.length() == 0) item { CircleEmpty("暂无课程动态", "分享第一篇笔记，与圈友讨论。") }
                    items((0 until posts.length()).map { posts.getJSONObject(it) }, key = { it.getString("id") }) { p ->
                        Card(onClick = {
                            if (!busy) { comments = JSONArray(); comment = ""; post = p; selection = selection.detail(p.getString("id")) }
                        }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    CircleAvatar(p.optString("author"))
                                    Column {
                                        Text(p.optString("author"), style = MaterialTheme.typography.titleMedium)
                                        Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                            .format(java.util.Date(p.optLong("created") * 1000)), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (p.optString("summary").isNotBlank()) Text(p.optString("summary"),
                                    style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(circlePreview(p.optString("body")), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text("知识点 ${p.optJSONArray("points")?.length() ?: 0}" + if (p.optBoolean("has_image")) " · 含板书图" else "",
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    nextOffset?.let { offset -> item {
                        TextButton(enabled = !busy, onClick = { run {
                            val page = client.json("/" + requireNotNull(circle) + "/posts?offset=$offset")
                            val combined = JSONArray(posts.toString())
                            val extra = page.getJSONArray("posts")
                            for (i in 0 until extra.length()) combined.put(extra.getJSONObject(i))
                            posts = combined
                            nextOffset = if (page.isNull("next_offset")) null else page.optInt("next_offset")
                        } }) { Text("加载更多") }
                    } }
                }
                Button(onClick = { selection = selection.publish(); target = null }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { Text("分享笔记") }
            }
            publishing -> {
                val n = reading?.takeIf { loadedId == selection.note && loadedId != null }?.let { it.organized ?: it.original }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selection.note == null) {
                        item { Text("选择一篇已完成笔记", style = MaterialTheme.typography.titleLarge) }
                        if (notes.isEmpty()) item { CircleEmpty("暂无可分享笔记", "完成笔记后即可选择发布。") }
                        items(notes, key = { it.id }) { note ->
                            OutlinedButton(onClick = {
                                reading = null; loadedId = null; selection = selection.selectNote(note.id)
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(note.displayTitle(null)) }
                        }
                    } else {
                        item { TextButton(enabled = !busy, onClick = {
                            selection = selection.copy(note = null, image = false); reading = null; loadedId = null
                        }) { Text("重新选择笔记") } }
                        if (n != null) item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("发布预览", style = MaterialTheme.typography.titleLarge)
                                Text(circleBody(shareBody(n)))
                                n.summary?.let { Text("摘要：" + it.text) }
                                n.keyPoints.forEach { Text("知识点：" + it.text) }
                                Row(Modifier.fillMaxWidth().toggleable(selection.image, enabled = !busy, role = Role.Checkbox) {
                                    selection = selection.copy(image = it)
                                }, verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(selection.image, null, enabled = !busy); Text("同时分享本篇板书图")
                                }
                            }
                        }
                    }
                    if (circle == null) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("发布到", style = MaterialTheme.typography.titleLarge)
                                OutlinedButton(enabled = !busy, onClick = { enrollmentError = null; enrollment = "join" }) { Text("加入学习圈") }
                                OutlinedButton(enabled = !busy, onClick = { enrollmentError = null; enrollment = "create" }) { Text("创建课程圈") }
                            }
                        }
                        items((0 until circles.length()).map { circles.getJSONObject(it) }, key = { it.getString("id") }) { c ->
                            FilterChip(selected = target == c.getString("id"), enabled = !busy,
                                onClick = { target = c.getString("id") }, label = { Text(c.getString("name")) })
                        }
                    } else item { Text("发布到 · $circleName", color = MaterialTheme.colorScheme.primary) }
                }
                val destinationName = (0 until circles.length()).map { circles.getJSONObject(it) }
                    .firstOrNull { it.optString("id") == (circle ?: target) }?.optString("name")?.takeIf { it.isNotBlank() }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(destinationName?.let { "发布到 · $it" } ?: "请先选择学习圈",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Button(enabled = !busy && n != null && destinationName != null,
                    modifier = Modifier.fillMaxWidth(), onClick = {
                        val shareImage = selection.image
                        val publishingId = loadedId
                        val destination = circle ?: target
                        run {
                            val dest = requireNotNull(destination)
                            require(publishingId != null && publishingId == selection.note)
                            val readingNow = requireNotNull(n)
                            val record = requireNotNull(repo.get(publishingId))
                            require(record.status == "complete" && record.trashedAt == null)
                            val doc = requireNotNull(repo.result(record))
                            val payload = JSONObject().put("body", shareBody(readingNow)).put("summary", readingNow.summary?.text.orEmpty())
                            val points = JSONArray()
                            readingNow.keyPoints.forEach { point ->
                                val item = JSONObject().put("text", point.text)
                                circlePolygon(point, doc, record.width, record.height, shareImage)?.let { polygon ->
                                    val array = JSONArray()
                                    polygon.forEach { xy -> array.put(JSONArray().put(xy[0]).put(xy[1])) }
                                    item.put("polygon", array)
                                }
                                points.put(item)
                            }
                            payload.put("points", points)
                            if (shareImage) {
                                val bytes = withContext(Dispatchers.IO) {
                                    val loaded = requireNotNull(ImageLoader.load(context, repo.imageUri(record), 1600))
                                    try {
                                        validateResultBinding(record, doc, loaded.originalWidth, loaded.originalHeight)
                                        val out = java.io.ByteArrayOutputStream()
                                        check(loaded.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out))
                                        out.toByteArray().also { require(it.size <= 4 * 1024 * 1024) }
                                    } finally { loaded.bitmap.recycle() }
                                }
                                payload.put("image", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                            }
                            client.json("/$dest/posts", "POST", payload)
                            selection = selection.feed(dest); reading = null; loadedId = null; target = null
                            posts = JSONArray(); notice = "笔记已发布"
                        }
                    }) { Text("确认发布") }
                }
            }
            selection.page == CirclePage.Detail && post != null -> {
                val p = requireNotNull(post)
                val path = "/" + requireNotNull(circle) + "/posts/" + p.getString("id")
                val listState = rememberLazyListState()
                var jumpToImage by remember(p) { mutableStateOf(false) }
                var bitmap by remember(p) { mutableStateOf<android.graphics.Bitmap?>(null) }
                var imageFailed by remember(p) { mutableStateOf(false) }
                var imageAttempt by remember(p) { mutableIntStateOf(0) }
                LaunchedEffect(p, imageAttempt) {
                    imageFailed = false
                    if (p.optBoolean("has_image")) try {
                        val bytes = client.image(requireNotNull(circle), p.getString("id"))
                        bitmap = withContext(Dispatchers.Default) { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { imageFailed = true }
                }
                val pts = p.optJSONArray("points")
                val imageIndex = 1 + (if (p.optString("summary").isNotBlank()) 1 else 0) +
                    (if ((pts?.length() ?: 0) > 0) 1 + (pts?.length() ?: 0) else 0)
                LaunchedEffect(jumpToImage, bitmap) {
                    if (jumpToImage && bitmap != null) {
                        listState.animateScrollToItem(imageIndex)
                        jumpToImage = false
                    }
                }
                LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircleAvatar(p.optString("author")); Text(p.optString("author"), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (p.optString("summary").isNotBlank()) item {
                        Column { Text("摘要", style = MaterialTheme.typography.titleLarge); Text(p.optString("summary")) }
                    }
                    if ((pts?.length() ?: 0) > 0) item { Text("知识点", style = MaterialTheme.typography.titleLarge) }
                    if (pts != null) items((0 until pts.length()).map { pts.getJSONObject(it) }) { point ->
                        if (p.optBoolean("has_image") && point.optJSONArray("polygon")?.length() == 4) {
                            TextButton(onClick = {
                                highlight = point.optJSONArray("polygon")
                                jumpToImage = true
                            }) { Text(point.optString("text")) }
                        } else Text(point.optString("text"))
                    }
                    bitmap?.let { bmp -> item {
                        Box(Modifier.fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height)) {
                            Image(bmp.asImageBitmap(), "共享板书", Modifier.fillMaxSize())
                            Canvas(Modifier.matchParentSize()) {
                                val poly = highlight
                                if (poly != null && poly.length() >= 3) {
                                    val path = Path()
                                    for (i in 0 until poly.length()) {
                                        val xy = poly.optJSONArray(i) ?: continue
                                        val x = (xy.optDouble(0) * size.width).toFloat()
                                        val y = (xy.optDouble(1) * size.height).toFloat()
                                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    }
                                    path.close(); drawPath(path, Color.Cyan, style = Stroke(4f))
                                }
                            }
                        }
                    } }
                    if (imageFailed) item {
                        TextButton(onClick = { imageAttempt++ }) { Text("板书图加载失败，点击重试") }
                    }
                    item { Column { Text("正文", style = MaterialTheme.typography.titleLarge); Text(circleBody(p.optString("body"))) } }
                    item { Text("评论", style = MaterialTheme.typography.titleLarge) }
                    items((0 until comments.length()).map { comments.getJSONObject(it) }) {
                        Text(it.optString("author") + "：" + it.optString("text"))
                    }
                    if (p.optBoolean("own")) item {
                        TextButton(enabled = !busy, onClick = { confirmWithdraw = true }) { Text("撤回帖子") }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(comment, { comment = it.take(1000) }, Modifier.weight(1f), label = { Text("评论") })
                    Button(enabled = comment.isNotBlank() && !busy, onClick = { run {
                        client.json("$path/comments", "POST", JSONObject().put("text", comment))
                        comment = ""; refresh()
                    } }) { Text("发送") }
                }
            }
        }
    }
}
