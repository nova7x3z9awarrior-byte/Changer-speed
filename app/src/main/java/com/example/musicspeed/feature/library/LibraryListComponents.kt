package com.example.musicspeed.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.PlaylistCollageArtwork
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.feature.FolderGroup
import com.example.musicspeed.feature.MediaGroup
import com.example.musicspeed.feature.PlaylistUiModel
import com.example.musicspeed.playback.MiniPlayerState

@Composable
fun TrackListBody(
    tracks: List<TrackEntity>,
    currentTrackId: String?,
    favoriteIds: Set<String>,
    emptyTitle: String,
    emptySubtitle: String,
    onPlayTrack: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onShareTrack: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onHideTrack: (TrackEntity) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
    onRemoveFromPlaylist: ((TrackEntity) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState()
) {
    if (tracks.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(emptyTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(6.dp))
            Text(emptySubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScan,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("empty_scan_button")
                ) {
                    Text("Scan Device")
                }
                OutlinedButton(
                    onClick = onImport,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("empty_import_button")
                ) {
                    Text("Open Files")
                }
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("library_track_list")
        ) {
            items(
                items = tracks,
                key = { it.id },
                contentType = { "track" }
            ) { track ->
                TrackRowItem(
                    track = track,
                    isActive = track.id == currentTrackId,
                    isFavorite = track.id in favoriteIds,
                    onClick = onPlayTrack,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite,
                    onShareTrack = onShareTrack,
                    onShowDetails = onShowDetails,
                    onHideTrack = onHideTrack,
                    onDeleteTrack = onDeleteTrack,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onRemoveFromPlaylist = onRemoveFromPlaylist
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                    thickness = 0.7.dp
                )
            }
        }
        LazyListFastScrollbar(
            listState = listState,
            itemCount = tracks.size,
            previewForIndex = { idx ->
                tracks.getOrNull(idx)?.let { t ->
                    FastScrollPreviewItem(
                        title = t.title,
                        uriString = t.uriString,
                        albumId = t.albumId,
                        lastModifiedMs = t.lastModifiedMs
                    )
                }
            }
        )
    }
}

@Composable
fun TrackRowItem(
    track: TrackEntity,
    isActive: Boolean,
    isFavorite: Boolean,
    onClick: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onShareTrack: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onHideTrack: (TrackEntity) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onRemoveFromPlaylist: ((TrackEntity) -> Unit)? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .clickable { onClick(track) }
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            .testTag("track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtworkBox(
            uriString = track.uriString,
            albumId = track.albumId,
            lastModifiedMs = track.lastModifiedMs,
            size = 50.dp,
            cornerRadius = 4.dp,
            isActive = isActive
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Normal),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.ifBlank { "<unknown artist>" },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isFavorite) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Favorited",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp).testTag("track_menu_${track.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Add to Playlist") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist(track)
                    },
                    modifier = Modifier.testTag("menu_add_to_playlist_${track.id}")
                )
                DropdownMenuItem(
                    text = { Text(if (isFavorite) "Remove from Favorites" else "Add to Favorites") },
                    leadingIcon = {
                        Icon(
                            if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite(track)
                    },
                    modifier = Modifier.testTag("menu_favorite_${track.id}")
                )
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onShareTrack(track)
                    },
                    modifier = Modifier.testTag("menu_share_${track.id}")
                )
                DropdownMenuItem(
                    text = { Text("Details") },
                    leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onShowDetails(track)
                    },
                    modifier = Modifier.testTag("menu_details_${track.id}")
                )
                DropdownMenuItem(
                    text = { Text("Hide") },
                    leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onHideTrack(track)
                    },
                    modifier = Modifier.testTag("menu_hide_${track.id}")
                )
                DropdownMenuItem(
                    text = { Text("Delete from Device", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = {
                        menuExpanded = false
                        onDeleteTrack(track)
                    },
                    modifier = Modifier.testTag("menu_delete_${track.id}")
                )
                if (onRemoveFromPlaylist != null) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Remove from Playlist") },
                        leadingIcon = { Icon(Icons.Rounded.PlaylistRemove, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRemoveFromPlaylist(track)
                        }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext(track)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue(track)
                    }
                )
            }
        }
    }
}

@Composable
fun PlaylistsTabBody(
    playlists: List<PlaylistUiModel>,
    favoriteTracks: List<TrackEntity>,
    onCreateNewPlaylist: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenPlaylist: (PlaylistUiModel) -> Unit,
    onRenamePlaylist: (PlaylistEntity) -> Unit,
    onDeletePlaylist: (PlaylistEntity) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("playlists_list")
    ) {
        item(key = "create_new_playlist", contentType = "action") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 68.dp)
                    .clickable(onClick = onCreateNewPlaylist)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("create_new_playlist_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        text = "Create New Playlist",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Organize custom song collections",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
        }

        item(key = "favorites_pinned", contentType = "favorites") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 72.dp)
                    .clickable(onClick = onOpenFavorites)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("favorites_playlist_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (favoriteTracks.isNotEmpty()) {
                        PlaylistCollageArtwork(tracks = favoriteTracks, size = 50.dp)
                    } else {
                        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        text = "Favorites",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${favoriteTracks.size} song(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
        }

        items(
            items = playlists,
            key = { it.playlist.playlistId },
            contentType = { "playlist" }
        ) { model ->
            var menuOpen by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 72.dp)
                    .clickable { onOpenPlaylist(model) }
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
                    .testTag("playlist_row_${model.playlist.playlistId}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaylistCollageArtwork(tracks = model.tracks, size = 50.dp)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(
                        text = model.playlist.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${model.tracks.size} song(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onOpenPlaylist(model)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onRenamePlaylist(model.playlist)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                onDeletePlaylist(model.playlist)
                            }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
        }
    }
}

@Composable
fun FolderListBody(
    folders: List<FolderGroup>,
    onSelectFolder: (FolderGroup) -> Unit,
    onScan: () -> Unit,
    onBackToLibrary: () -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackToLibrary, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to library")
            }
            Text(
                text = "Folders (${folders.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (folders.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("No audio folders found yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onScan, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text("Scan Device")
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("folders_list")
                ) {
                    items(folders, key = { it.folderPath }, contentType = { "folder" }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 72.dp)
                                .clickable { onSelectFolder(folder) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f).padding(start = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = folder.folderName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${folder.tracks.size} song(s) • ${folder.folderPath}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
                    }
                }
                LazyListFastScrollbar(
                    listState = listState,
                    itemCount = folders.size,
                    previewForIndex = { idx ->
                        folders.getOrNull(idx)?.let { f ->
                            val rep = f.tracks.firstOrNull()
                            FastScrollPreviewItem(
                                title = f.folderName,
                                uriString = rep?.uriString,
                                albumId = rep?.albumId ?: 0L,
                                lastModifiedMs = rep?.lastModifiedMs ?: 0L
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun GroupListBody(
    groups: List<MediaGroup>,
    isAlbum: Boolean,
    emptyMessage: String,
    onSelectGroup: (MediaGroup) -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    if (groups.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onScan, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Scan Device") }
                OutlinedButton(onClick = onImport, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Open Files") }
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(groups, key = { it.name }, contentType = { "group" }) { group ->
                val rep = group.tracks.firstOrNull()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 72.dp)
                        .clickable { onSelectGroup(group) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtworkBox(
                        uriString = rep?.uriString,
                        albumId = rep?.albumId ?: 0L,
                        lastModifiedMs = rep?.lastModifiedMs ?: 0L,
                        size = 50.dp,
                        cornerRadius = 4.dp,
                        fallbackIcon = if (isAlbum) Icons.Rounded.Album else Icons.Rounded.Person
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(start = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Normal),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${group.tracks.size} song(s)",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
            }
        }
        LazyListFastScrollbar(
            listState = listState,
            itemCount = groups.size,
            previewForIndex = { idx ->
                groups.getOrNull(idx)?.let { g ->
                    val rep = g.tracks.firstOrNull()
                    FastScrollPreviewItem(
                        title = g.name,
                        uriString = rep?.uriString,
                        albumId = rep?.albumId ?: 0L,
                        lastModifiedMs = rep?.lastModifiedMs ?: 0L
                    )
                }
            }
        )
    }
}

@Composable
fun DrillDownTrackList(
    headerTitle: String,
    tracks: List<TrackEntity>,
    currentTrackId: String?,
    favoriteIds: Set<String>,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onShareTrack: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onHideTrack: (TrackEntity) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onRemoveFromPlaylist: ((TrackEntity) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState()
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("No songs here yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(tracks, key = { it.id }, contentType = { "track" }) { track ->
                        TrackRowItem(
                            track = track,
                            isActive = track.id == currentTrackId,
                            isFavorite = track.id in favoriteIds,
                            onClick = onPlayTrack,
                            onAddToPlaylist = onAddToPlaylist,
                            onToggleFavorite = onToggleFavorite,
                            onShareTrack = onShareTrack,
                            onShowDetails = onShowDetails,
                            onHideTrack = onHideTrack,
                            onDeleteTrack = onDeleteTrack,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onRemoveFromPlaylist = onRemoveFromPlaylist
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
                    }
                }
                LazyListFastScrollbar(
                    listState = listState,
                    itemCount = tracks.size,
                    previewForIndex = { idx ->
                        tracks.getOrNull(idx)?.let { t ->
                            FastScrollPreviewItem(
                                title = t.title,
                                uriString = t.uriString,
                                albumId = t.albumId,
                                lastModifiedMs = t.lastModifiedMs
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun MiniPlayerStrip(
    state: MiniPlayerState,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit,
    onDragOpenDelta: ((Float) -> Unit)? = null,
    onDragOpenEnd: ((shouldOpen: Boolean, velocityY: Float) -> Unit)? = null
) {
    val track = state.currentTrack ?: return
    var totalDragY by remember { mutableFloatStateOf(0f) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(onDragOpenDelta, onDragOpenEnd) {
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        totalDragY = 0f
                        velocityTracker.resetTracking()
                    },
                    onDragEnd = {
                        val velY = velocityTracker.calculateVelocity().y
                        val shouldOpen = totalDragY < -52f || velY < -650f
                        if (onDragOpenEnd != null) {
                            onDragOpenEnd(shouldOpen, velY)
                        } else if (shouldOpen) {
                            onOpenPlayer()
                        }
                        totalDragY = 0f
                    },
                    onDragCancel = {
                        onDragOpenEnd?.invoke(false, 0f)
                        totalDragY = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount < 0f || totalDragY < 0f) {
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            totalDragY = (totalDragY + dragAmount).coerceAtMost(0f)
                            onDragOpenDelta?.invoke(totalDragY)
                        }
                    }
                )
            }
            .clickable(onClick = onOpenPlayer)
            .testTag("mini_player_bar")
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrackArtworkBox(
                    uriString = track.uriString,
                    albumId = track.albumId,
                    lastModifiedMs = track.lastModifiedMs,
                    size = 44.dp,
                    cornerRadius = 5.dp,
                    isActive = true
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist.ifBlank { "<unknown artist>" },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onTogglePlay,
                    enabled = !state.isLoadingTrack,
                    modifier = Modifier.size(48.dp).testTag("mini_player_play_pause")
                ) {
                    if (state.isLoadingTrack) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
