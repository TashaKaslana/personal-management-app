package com.example.personal_management_app.ui.screen.note_screen

import android.content.ContentValues.TAG
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.personal_management_app.data.sync.SyncEvent
import com.example.personal_management_app.dtos.toCompose
import com.example.personal_management_app.ui.components.main_layout.MainTopBar
import com.example.personal_management_app.ui.components.note.NoteContentPreview
import com.example.personal_management_app.ui.components.note.NoteHeading
import com.example.personal_management_app.ui.components.note.NoteSyncIndicators
import com.example.personal_management_app.ui.components.note.NoteThemedSurface
import com.example.personal_management_app.ui.components.note.buildStyledText
import com.example.personal_management_app.ui.components.note.checkboxProgress
import com.example.personal_management_app.ui.components.note.loadTitleSpans
import com.example.personal_management_app.ui.components.note.noteContentColor
import com.example.personal_management_app.ui.components.tag.TagChip
import com.example.personal_management_app.ui.layouts.MainLayout
import com.example.personal_management_app.viewmodel.NoteViewModel
import com.example.personal_management_app.viewmodel.TagViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NoteScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: NoteViewModel = hiltViewModel(),
    tagViewModel: TagViewModel = hiltViewModel()
) {
    var searchQuery by remember { mutableStateOf("") }
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val maintenanceState by viewModel.maintenanceState.collectAsStateWithLifecycle()
    val tags by tagViewModel.tags.collectAsStateWithLifecycle()
    val tagColors = remember(tags) { tags.associate { it.name to it.color } }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(tags) { viewModel.loadNotes() }

    LaunchedEffect(Unit) {
        viewModel.syncEvents.collect { event ->
            val message = when (event) {
                is SyncEvent.NoteConflictCopyCreated ->
                    "Phát hiện xung đột: đã tạo bản sao \"${event.title}\""
                is SyncEvent.NoteRestoredAsCopy ->
                    "Ghi chú đã bị xóa trên máy chủ — đã lưu bản sao \"${event.title}\""
                is SyncEvent.NoteAccessRevokedCopyCreated ->
                    "Quyền truy cập đã bị thu hồi — đã lưu bản sao cá nhân \"${event.title}\""
                is SyncEvent.NotificationActionExpired ->
                    event.message
                is SyncEvent.AuthExpired ->
                    event.message
                is SyncEvent.SyncFailed ->
                    "Đồng bộ thất bại: ${event.message}"
                is SyncEvent.SyncCompleted -> null
            }
            if (message != null) {
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Long
                )
            }
        }
    }

    val panelUserMeta by viewModel.panelUserMeta.collectAsStateWithLifecycle()
    val notesList = remember(notes, panelUserMeta, searchQuery) {
        viewModel.filterNotes(archived = false, query = searchQuery)
    }
    val pinnedPanels = remember(notes, searchQuery) {
        viewModel.filterPinnedPanels(query = searchQuery)
    }

    MainLayout(
        navController = navController,
        currentTab = 0,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = { onMenuClick ->
            MainTopBar(
                navController = navController,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onMenuClick = onMenuClick
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (isSyncing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }

            if (maintenanceState.isUnderMaintenance) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = "Đang bảo trì",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = buildString {
                                append(maintenanceState.message?.takeIf { it.isNotBlank() } ?: "Hệ thống đang bảo trì")
                                append(" — chế độ ngoại tuyến đang bật, dữ liệu sẽ tự động đồng bộ khi hoàn tất")
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.retryFromMaintenance() }) {
                            Text(
                                text = "Thử lại",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            } else if (!isOnline) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = "Ngoại tuyến",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Đang ngoại tuyến — thay đổi sẽ tự động đồng bộ khi có mạng",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { viewModel.refresh() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (notesList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Không tìm thấy ghi chú nào phù hợp với \"$searchQuery\""
                            } else {
                                "Chưa có ghi chú nào.\nNhấn nút '+' bên dưới để tạo ghi chú mới!"
                            },
                            fontSize = 15.sp,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val headerText = if (searchQuery.isNotBlank()) {
                        "KẾT QUẢ TÌM KIẾM (${notesList.size})"
                    } else {
                        val hasPinned = notesList.any { it.isPinned }
                        if (hasPinned) "ĐÃ GHIM" else "TẤT CẢ GHI CHÚ"
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        if (pinnedPanels.isNotEmpty()) {
                            Text(
                                text = "BẢNG ĐÃ GHIM (${pinnedPanels.size})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.Gray,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                            ) {
                                lazyRowItems(pinnedPanels, key = { "${it.note.id}:${it.panel.id}" }) { item ->
                                    val panelBg = item.panel.backgroundColor ?: item.note.backgroundColor
                                    val panelColor = noteContentColor(panelBg)
                                    NoteThemedSurface(
                                        background = panelBg,
                                        onClick = {
                                            navController.navigate("notes/${item.note.id}/edit?panelId=${item.panel.id}")
                                        },
                                        modifier = Modifier.width(164.dp)
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(10.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PushPin,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = item.panel.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = panelColor,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = item.note.title.ifBlank { "Không tiêu đề" },
                                                fontSize = 10.sp,
                                                color = panelColor.copy(alpha = 0.7f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.panel.showProgress) {
                                                val (checked, total) = item.panel.checkboxProgress()
                                                val pct = if (total == 0) 0 else (checked * 100) / total
                                                Text(
                                                    text = "$pct% ($checked/$total)",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = headerText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Gray,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalItemSpacing = 10.dp,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(notesList, key = { it.id }) { note ->
                                val contentColor = noteContentColor(note.backgroundColor)
                                var menuExpanded by remember(note.id) { mutableStateOf(false) }
                                Box {
                                NoteThemedSurface(background = note.backgroundColor, modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(onClick = { Log.d(TAG, "NoteScreen: ${note.id}"); navController.navigate("notes/${note.id}/edit") }, onLongClick = { menuExpanded = true })
                                            .padding(14.dp)
                                    ) {
                                        Text(
                                            text = buildStyledText(
                                                note.title,
                                                loadTitleSpans(note.content)
                                            ),
                                            style = note.titleStyle.toCompose().copy(
                                                color = contentColor,
                                                fontSize = when {
                                                    note.titleStyle.fontSize >= NoteHeading.H1.fontSize -> 16.sp
                                                    note.titleStyle.fontSize >= NoteHeading.H2.fontSize -> 14.sp
                                                    else -> 13.sp
                                                }
                                            ),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        NoteContentPreview(
                                            content = note.content,
                                            contentColor = contentColor
                                        )
                                        if (note.tags.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                                maxLines = 2
                                            ) {
                                                note.tags.forEach { name ->
                                                    TagChip(
                                                        name = name,
                                                        color = tagColors[name]
                                                    )
                                                }
                                            }
                                        }
                                        NoteSyncIndicators(
                                            syncState = note.syncState,
                                            isConflictCopy = note.isConflictCopy,
                                            contentColor = contentColor,
                                            isShared = note.collaboratorCount > 0 || !note.accessRole.equals("OWNER", ignoreCase = true),
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                }
                                androidx.compose.material3.DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    DropdownMenuItem(text = { Text(if (note.isPinned) "Bỏ ghim" else "Ghim") }, leadingIcon = { Icon(Icons.Filled.PushPin, null) }, onClick = { viewModel.pinNote(note.id, !note.isPinned); menuExpanded = false })
                                    DropdownMenuItem(text = { Text("Sao chép") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) }, onClick = { viewModel.duplicateNote(note); menuExpanded = false })
                                    if (note.accessRole.equals("OWNER", true)) DropdownMenuItem(text = { Text("Xóa") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { viewModel.deleteNote(note.id); menuExpanded = false })
                                }
                                }
                            }
                            item(key = "scrollable-empty-tail") {
                                Spacer(modifier = Modifier.fillMaxWidth().height(560.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
