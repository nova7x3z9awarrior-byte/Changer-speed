package com.example.musicspeed.feature.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.ArtRevisionRegistry
import com.example.musicspeed.core.ui.PlaylistCollageArtwork
import com.example.musicspeed.core.ui.StudioDropdownDivider
import com.example.musicspeed.core.ui.StudioDropdownMenu
import com.example.musicspeed.core.ui.StudioDropdownMenuItem
import com.example.musicspeed.core.ui.TrackArtworkBox
import com.example.musicspeed.core.ui.TrackRowArtworkLeaf
import com.example.musicspeed.core.ui.ViewportArtworkEffect
import com.example.musicspeed.core.util.DevicePerformanceProfile
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.feature.FolderGroup
import com.example.musicspeed.feature.MediaGroup
import com.example.musicspeed.feature.PlaylistUiModel
import com.example.musicspeed.playback.MiniPlayerState
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import java.util.Locale
import kotlin.math.abs

private val RowShape10 = RoundedCornerShape(10.dp)
private val RowShape12 = RoundedCornerShape(12.dp)
private val RowShape14 = RoundedCornerShape(14.dp)

@Immutable
class TrackRowStyleCache(
    val targetThumbPx: Int,
    val rowHeightDp: Dp,
    val iconTileBg: Color,
    val accentTintActive: Color,
    val dividerColor: Color,
    val dividerStrokePx: Float,
    val primaryColor: Color,
    val onBackgroundColor: Color,
    val onSurfaceVariantColor: Color,
    val iconMutedTint: Color,
    val titleActiveStyle: TextStyle,
    val titleInactiveStyle: TextStyle,
    val subtitleStyle: TextStyle,
    val musicPainter: VectorPainter,
    val albumPainter: VectorPainter,
    val personPainter: VectorPainter,
    val playlistPainter: VectorPainter,
    val folderPainter: VectorPainter,
    val favoritePainter: VectorPainter,
    val moreVertPainter: VectorPainter,
    val favColorFilter: ColorFilter,
    val moreColorFilter: ColorFilter,
    val folderColorFilter: ColorFilter
)

@Composable
fun rememberTrackRowStyleCache(): TrackRowStyleCache {
    val context = LocalContext.current
    val density = LocalDensity.current
    val extras = LocalStudioThemeExtras.current
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    val targetThumbPx = remember(context) { DevicePerformanceProfile.resolve(context).listThumbPx }
    val dividerStrokePx = with(density) { 0.7.dp.toPx() }
    val musicPainter = rememberVectorPainter(Icons.Rounded.MusicNote)
    val albumPainter = rememberVectorPainter(Icons.Rounded.Album)
    val personPainter = rememberVectorPainter(Icons.Rounded.Person)
    val playlistPainter = rememberVectorPainter(Icons.AutoMirrored.Rounded.QueueMusic)
    val folderPainter = rememberVectorPainter(Icons.Rounded.Folder)
    val favoritePainter = rememberVectorPainter(Icons.Rounded.Favorite)
    val moreVertPainter = rememberVectorPainter(Icons.Rounded.MoreVert)

    return remember(
        targetThumbPx,
        dividerStrokePx,
        extras.iconTileBg,
        extras.accentTint,
        extras.fontSizeScale,
        colorScheme.outline,
        colorScheme.primary,
        colorScheme.onBackground,
        colorScheme.onSurfaceVariant,
        typography.titleMedium,
        typography.bodySmall,
        musicPainter,
        albumPainter,
        personPainter,
        playlistPainter,
        folderPainter,
        favoritePainter,
        moreVertPainter
    ) {
        val rowHeightDp = if (extras.fontSizeScale > 1.05f) 74.dp else 68.dp
        val activeTint = extras.accentTint.copy(alpha = 0.42f)
        val divider = colorScheme.outline.copy(alpha = 0.55f)
        val mutedTint = colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        TrackRowStyleCache(
            targetThumbPx = targetThumbPx,
            rowHeightDp = rowHeightDp,
            iconTileBg = extras.iconTileBg,
            accentTintActive = activeTint,
            dividerColor = divider,
            dividerStrokePx = dividerStrokePx,
            primaryColor = colorScheme.primary,
            onBackgroundColor = colorScheme.onBackground,
            onSurfaceVariantColor = colorScheme.onSurfaceVariant,
            iconMutedTint = mutedTint,
            titleActiveStyle = typography.titleMedium.copy(
                color = colorScheme.primary,
                fontSize = (14.5f * extras.fontSizeScale).sp,
                fontWeight = FontWeight.SemiBold
            ),
            titleInactiveStyle = typography.titleMedium.copy(
                color = colorScheme.onBackground,
                fontSize = (14.5f * extras.fontSizeScale).sp,
                fontWeight = FontWeight.Medium
            ),
            subtitleStyle = typography.bodySmall.copy(
                color = colorScheme.onSurfaceVariant,
                fontSize = (12.5f * extras.fontSizeScale).sp
            ),
            musicPainter = musicPainter,
            albumPainter = albumPainter,
            personPainter = personPainter,
            playlistPainter = playlistPainter,
            folderPainter = folderPainter,
            favoritePainter = favoritePainter,
            moreVertPainter = moreVertPainter,
            favColorFilter = ColorFilter.tint(colorScheme.primary),
            moreColorFilter = ColorFilter.tint(colorScheme.onSurfaceVariant),
            folderColorFilter = ColorFilter.tint(colorScheme.primary)
        )
    }
}

@Composable
fun SkeletonLibraryList(
    modifier: Modifier = Modifier,
    rowCount: Int = 9
) {
    val extras = LocalStudioThemeExtras.current
    val baseTile = extras.iconTileBg
    val shimmerHi = MaterialTheme.colorScheme.onSurfaceVariant
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    val pulseAlpha = if (extras.uiAnimationsEnabled) {
        val transition = rememberInfiniteTransition(label = "library_skeleton_pulse")
        transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        ).value
    } else {
        0.45f
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .testTag("library_skeleton_loading")
            .drawWithCache {
                val rowHeightPx = 68.dp.toPx()
                val horizontalPadPx = 16.dp.toPx()
                val tileSizePx = 44.dp.toPx()
                val tileRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                val barRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                val dotRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                val dividerStrokePx = 0.7.dp.toPx()
                val textStartX = horizontalPadPx + tileSizePx + 14.dp.toPx()
                val titleHeightPx = 13.dp.toPx()
                val subtitleHeightPx = 10.dp.toPx()
                val dotSizePx = 4.dp.toPx()
                val titleFractions = floatArrayOf(0.56f, 0.44f, 0.62f, 0.48f, 0.58f, 0.40f)
                val subtitleFractions = floatArrayOf(0.36f, 0.28f, 0.42f, 0.31f, 0.35f, 0.26f)

                onDrawBehind {
                    val availableTextW = (size.width - textStartX - 64.dp.toPx()).coerceAtLeast(48f)
                    val maxRows = ((size.height / rowHeightPx).toInt() + 1).coerceAtMost(rowCount)
                    val barColor = shimmerHi.copy(alpha = pulseAlpha * 0.42f)
                    val subBarColor = shimmerHi.copy(alpha = pulseAlpha * 0.26f)
                    val tileColor = baseTile.copy(alpha = (0.72f + pulseAlpha * 0.28f).coerceAtMost(1f))
                    val dotX = size.width - 34.dp.toPx()

                    for (i in 0 until maxRows) {
                        val topY = i * rowHeightPx
                        val tileY = topY + (rowHeightPx - tileSizePx) * 0.5f
                        drawRoundRect(
                            color = tileColor,
                            topLeft = Offset(horizontalPadPx, tileY),
                            size = Size(tileSizePx, tileSizePx),
                            cornerRadius = tileRadius
                        )

                        val titleW = availableTextW * titleFractions[i % titleFractions.size]
                        val subW = availableTextW * subtitleFractions[i % subtitleFractions.size]
                        val titleY = topY + rowHeightPx * 0.33f
                        val subY = titleY + titleHeightPx + 7.dp.toPx()

                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(textStartX, titleY),
                            size = Size(titleW, titleHeightPx),
                            cornerRadius = barRadius
                        )
                        drawRoundRect(
                            color = subBarColor,
                            topLeft = Offset(textStartX, subY),
                            size = Size(subW, subtitleHeightPx),
                            cornerRadius = barRadius
                        )

                        // Lightweight 3-dot placeholder indicator
                        val centerDotY = topY + rowHeightPx * 0.5f - dotSizePx * 0.5f
                        drawRoundRect(
                            color = subBarColor,
                            topLeft = Offset(dotX, centerDotY - 6.dp.toPx()),
                            size = Size(dotSizePx, dotSizePx),
                            cornerRadius = dotRadius
                        )
                        drawRoundRect(
                            color = subBarColor,
                            topLeft = Offset(dotX, centerDotY),
                            size = Size(dotSizePx, dotSizePx),
                            cornerRadius = dotRadius
                        )
                        drawRoundRect(
                            color = subBarColor,
                            topLeft = Offset(dotX, centerDotY + 6.dp.toPx()),
                            size = Size(dotSizePx, dotSizePx),
                            cornerRadius = dotRadius
                        )

                        val lineY = topY + rowHeightPx - dividerStrokePx * 0.5f
                        drawLine(
                            color = dividerColor,
                            start = Offset(0f, lineY),
                            end = Offset(size.width, lineY),
                            strokeWidth = dividerStrokePx
                        )
                    }
                }
            }
    )
}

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
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState()
) {
    if (tracks.isEmpty()) {
        if (isLoading) {
            SkeletonLibraryList()
            return
        }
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

    val styleCache = rememberTrackRowStyleCache()
    val artRevisionRegistry = remember(listState) { ArtRevisionRegistry() }

    ViewportArtworkEffect(
        listState = listState,
        items = tracks,
        targetPx = styleCache.targetThumbPx,
        artRevisionRegistry = artRevisionRegistry,
        uriProvider = { it.uriString },
        albumIdProvider = { it.albumId },
        lastModifiedProvider = { it.lastModifiedMs },
        albumNameProvider = { it.album }
    )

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
                    onRemoveFromPlaylist = onRemoveFromPlaylist,
                    styleCache = styleCache,
                    artRevisionRegistry = artRevisionRegistry
                )
            }
        }
        LazyListFastScrollbar(
            listState = listState,
            itemCount = tracks.size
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
    onRemoveFromPlaylist: ((TrackEntity) -> Unit)? = null,
    styleCache: TrackRowStyleCache = rememberTrackRowStyleCache(),
    artRevisionRegistry: ArtRevisionRegistry? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val subText = remember(track.id, track.artist, track.durationMs) {
        val artistLabel = track.artist.ifBlank { "<unknown artist>" }
        if (track.durationMs > 0L) {
            "$artistLabel • ${FormatUtils.formatTimeMs(track.durationMs)}"
        } else {
            artistLabel
        }
    }
    val rowClickAction = remember(track, onClick) { { onClick(track) } }
    val openMenuAction = remember { { menuExpanded = true } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(styleCache.rowHeightDp)
            .drawBehind {
                val y = size.height - styleCache.dividerStrokePx * 0.5f
                drawLine(
                    color = styleCache.dividerColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = styleCache.dividerStrokePx
                )
            }
            .clickable(onClick = rowClickAction)
            .padding(start = 16.dp, end = 24.dp)
            .testTag("track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackRowArtworkLeaf(
            uriString = track.uriString,
            albumId = track.albumId,
            lastModifiedMs = track.lastModifiedMs,
            targetPx = styleCache.targetThumbPx,
            size = 44.dp,
            cornerRadius = 10.dp,
            tileBgColor = styleCache.iconTileBg,
            iconTintColor = if (isActive) styleCache.primaryColor else styleCache.iconMutedTint,
            fallbackPainter = styleCache.musicPainter,
            artRevisionRegistry = artRevisionRegistry
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            BasicText(
                text = track.title,
                style = if (isActive) styleCache.titleActiveStyle else styleCache.titleInactiveStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            BasicText(
                text = subText,
                style = styleCache.subtitleStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isFavorite) {
            Spacer(
                modifier = Modifier
                    .size(16.dp)
                    .semantics { contentDescription = "Favorited" }
                    .drawBehind {
                        with(styleCache.favoritePainter) {
                            draw(size = size, colorFilter = styleCache.favColorFilter)
                        }
                    }
            )
        }

        Box {
            Spacer(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Track options"
                    }
                    .clickable(onClick = openMenuAction)
                    .drawBehind {
                        val iconPx = 24.dp.toPx()
                        val offset = (size.width - iconPx) * 0.5f
                        translate(left = offset, top = (size.height - iconPx) * 0.5f) {
                            with(styleCache.moreVertPainter) {
                                draw(size = Size(iconPx, iconPx), colorFilter = styleCache.moreColorFilter)
                            }
                        }
                    }
                    .testTag("track_menu_${track.id}")
            )
            if (menuExpanded) {
                StudioDropdownMenu(
                    expanded = true,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    StudioDropdownMenuItem(
                        text = "Add to Playlist",
                        leadingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist(track)
                        },
                        modifier = Modifier.testTag("menu_add_to_playlist_${track.id}")
                    )
                    StudioDropdownMenuItem(
                        text = if (isFavorite) "Remove from Favorites" else "Add to Favorites",
                        leadingIcon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        isSelected = isFavorite,
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite(track)
                        },
                        modifier = Modifier.testTag("menu_favorite_${track.id}")
                    )
                    StudioDropdownMenuItem(
                        text = "Share",
                        leadingIcon = Icons.Rounded.Share,
                        onClick = {
                            menuExpanded = false
                            onShareTrack(track)
                        },
                        modifier = Modifier.testTag("menu_share_${track.id}")
                    )
                    StudioDropdownMenuItem(
                        text = "Details",
                        leadingIcon = Icons.Rounded.Info,
                        onClick = {
                            menuExpanded = false
                            onShowDetails(track)
                        },
                        modifier = Modifier.testTag("menu_details_${track.id}")
                    )
                    StudioDropdownMenuItem(
                        text = "Hide",
                        leadingIcon = Icons.Rounded.VisibilityOff,
                        onClick = {
                            menuExpanded = false
                            onHideTrack(track)
                        },
                        modifier = Modifier.testTag("menu_hide_${track.id}")
                    )
                    StudioDropdownMenuItem(
                        text = "Delete from Device",
                        leadingIcon = Icons.Rounded.DeleteOutline,
                        isDestructive = true,
                        onClick = {
                            menuExpanded = false
                            onDeleteTrack(track)
                        },
                        modifier = Modifier.testTag("menu_delete_${track.id}")
                    )
                    if (onRemoveFromPlaylist != null) {
                        StudioDropdownDivider()
                        StudioDropdownMenuItem(
                            text = "Remove from Playlist",
                            leadingIcon = Icons.Rounded.PlaylistRemove,
                            onClick = {
                                menuExpanded = false
                                onRemoveFromPlaylist(track)
                            }
                        )
                    }
                    StudioDropdownDivider()
                    StudioDropdownMenuItem(
                        text = "Play next",
                        leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        onClick = {
                            menuExpanded = false
                            onPlayNext(track)
                        }
                    )
                    StudioDropdownMenuItem(
                        text = "Add to queue",
                        leadingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                        onClick = {
                            menuExpanded = false
                            onAddToQueue(track)
                        }
                    )
                }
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
    onPlayAllTracks: (List<TrackEntity>) -> Unit = {},
    onPlayNextTracks: (List<TrackEntity>) -> Unit = {},
    onAddTracksToQueue: (List<TrackEntity>) -> Unit = {},
    listState: LazyListState = rememberLazyListState()
) {
    val extras = LocalStudioThemeExtras.current
    val styleCache = rememberTrackRowStyleCache()
    val artRevisionRegistry = remember(listState) { ArtRevisionRegistry() }

    ViewportArtworkEffect(
        listState = listState,
        items = playlists,
        targetPx = styleCache.targetThumbPx,
        artRevisionRegistry = artRevisionRegistry,
        uriProvider = { if (it.tracks.size in 1..3) it.tracks.first().uriString else null },
        albumIdProvider = { it.tracks.firstOrNull()?.albumId ?: 0L },
        lastModifiedProvider = { it.tracks.firstOrNull()?.lastModifiedMs ?: 0L },
        albumNameProvider = { it.tracks.firstOrNull()?.album ?: "" }
    )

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
                    .height(styleCache.rowHeightDp)
                    .drawBehind {
                        val y = size.height - styleCache.dividerStrokePx * 0.5f
                        drawLine(
                            color = styleCache.dividerColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = styleCache.dividerStrokePx
                        )
                    }
                    .clickable(onClick = onCreateNewPlaylist)
                    .padding(horizontal = 16.dp)
                    .testTag("create_new_playlist_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .drawBehind {
                            val r = 10.dp.toPx()
                            drawRoundRect(color = extras.accentTint, cornerRadius = CornerRadius(r, r))
                        }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = styleCache.primaryColor)
                }
                Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                    BasicText(
                        text = "Create New Playlist",
                        style = styleCache.titleActiveStyle.copy(fontFamily = ChakraPetchFontFamily),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    BasicText(
                        text = "Organize custom song collections",
                        style = styleCache.subtitleStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "favorites_pinned", contentType = "favorites") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(styleCache.rowHeightDp)
                    .drawBehind {
                        val y = size.height - styleCache.dividerStrokePx * 0.5f
                        drawLine(
                            color = styleCache.dividerColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = styleCache.dividerStrokePx
                        )
                    }
                    .clickable(onClick = onOpenFavorites)
                    .padding(horizontal = 16.dp)
                    .testTag("favorites_playlist_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (favoriteTracks.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .drawBehind {
                                val r = 10.dp.toPx()
                                drawRoundRect(color = styleCache.iconTileBg, cornerRadius = CornerRadius(r, r))
                            }
                    ) {
                        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = styleCache.primaryColor)
                    }
                } else if (favoriteTracks.size < 4) {
                    val first = favoriteTracks.first()
                    TrackRowArtworkLeaf(
                        uriString = first.uriString,
                        albumId = first.albumId,
                        lastModifiedMs = first.lastModifiedMs,
                        targetPx = styleCache.targetThumbPx,
                        size = 44.dp,
                        cornerRadius = 10.dp,
                        tileBgColor = styleCache.iconTileBg,
                        iconTintColor = styleCache.primaryColor,
                        fallbackPainter = styleCache.favoritePainter,
                        artRevisionRegistry = artRevisionRegistry
                    )
                } else {
                    PlaylistCollageArtwork(
                        tracks = favoriteTracks,
                        size = 44.dp,
                        cornerRadius = 10.dp,
                        artRevisionRegistry = artRevisionRegistry
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    BasicText(
                        text = "Favorites",
                        style = styleCache.titleInactiveStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    BasicText(
                        text = "${favoriteTracks.size} song(s)",
                        style = styleCache.subtitleStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (favoriteTracks.isNotEmpty()) {
                    var favMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        Spacer(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Favorites options"
                                }
                                .clickable { favMenuOpen = true }
                                .drawBehind {
                                    val iconPx = 24.dp.toPx()
                                    val offset = (size.width - iconPx) * 0.5f
                                    translate(left = offset, top = (size.height - iconPx) * 0.5f) {
                                        with(styleCache.moreVertPainter) {
                                            draw(size = Size(iconPx, iconPx), colorFilter = styleCache.moreColorFilter)
                                        }
                                    }
                                }
                                .testTag("favorites_menu_button")
                        )
                        if (favMenuOpen) {
                            StudioDropdownMenu(expanded = true, onDismissRequest = { favMenuOpen = false }) {
                                StudioDropdownMenuItem(
                                    text = "Open",
                                    leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    onClick = {
                                        favMenuOpen = false
                                        onOpenFavorites()
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Play all",
                                    leadingIcon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        favMenuOpen = false
                                        onPlayAllTracks(favoriteTracks)
                                    }
                                )
                                StudioDropdownDivider()
                                StudioDropdownMenuItem(
                                    text = "Play next",
                                    leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    onClick = {
                                        favMenuOpen = false
                                        onPlayNextTracks(favoriteTracks)
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Add to queue",
                                    leadingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    onClick = {
                                        favMenuOpen = false
                                        onAddTracksToQueue(favoriteTracks)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        items(
            items = playlists,
            key = { it.playlist.playlistId },
            contentType = { "playlist" }
        ) { model ->
            var menuOpen by remember { mutableStateOf(false) }
            val onOpenAction = remember(model, onOpenPlaylist) { { onOpenPlaylist(model) } }
            val onMenuAction = remember { { menuOpen = true } }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(styleCache.rowHeightDp)
                    .drawBehind {
                        val y = size.height - styleCache.dividerStrokePx * 0.5f
                        drawLine(
                            color = styleCache.dividerColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = styleCache.dividerStrokePx
                        )
                    }
                    .clickable(onClick = onOpenAction)
                    .padding(start = 16.dp, end = 24.dp)
                    .testTag("playlist_row_${model.playlist.playlistId}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (model.tracks.size < 4) {
                    val rep = model.tracks.firstOrNull()
                    TrackRowArtworkLeaf(
                        uriString = rep?.uriString,
                        albumId = rep?.albumId ?: 0L,
                        lastModifiedMs = rep?.lastModifiedMs ?: 0L,
                        targetPx = styleCache.targetThumbPx,
                        size = 44.dp,
                        cornerRadius = 10.dp,
                        tileBgColor = styleCache.iconTileBg,
                        iconTintColor = styleCache.iconMutedTint,
                        fallbackPainter = if (rep != null) styleCache.albumPainter else styleCache.playlistPainter,
                        artRevisionRegistry = artRevisionRegistry
                    )
                } else {
                    PlaylistCollageArtwork(
                        tracks = model.tracks,
                        size = 44.dp,
                        cornerRadius = 10.dp,
                        artRevisionRegistry = artRevisionRegistry
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    BasicText(
                        text = model.playlist.name,
                        style = styleCache.titleInactiveStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    BasicText(
                        text = "${model.tracks.size} song(s)",
                        style = styleCache.subtitleStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    Spacer(
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Playlist options"
                            }
                            .clickable(onClick = onMenuAction)
                            .drawBehind {
                                val iconPx = 24.dp.toPx()
                                val offset = (size.width - iconPx) * 0.5f
                                translate(left = offset, top = (size.height - iconPx) * 0.5f) {
                                    with(styleCache.moreVertPainter) {
                                        draw(size = Size(iconPx, iconPx), colorFilter = styleCache.moreColorFilter)
                                    }
                                }
                            }
                            .testTag("playlist_menu_${model.playlist.playlistId}")
                    )
                    if (menuOpen) {
                        StudioDropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }) {
                            StudioDropdownMenuItem(
                                text = "Open",
                                leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                onClick = {
                                    menuOpen = false
                                    onOpenPlaylist(model)
                                }
                            )
                            if (model.tracks.isNotEmpty()) {
                                StudioDropdownMenuItem(
                                    text = "Play all",
                                    leadingIcon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        menuOpen = false
                                        onPlayAllTracks(model.tracks)
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Play next",
                                    leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    onClick = {
                                        menuOpen = false
                                        onPlayNextTracks(model.tracks)
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Add to queue",
                                    leadingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    onClick = {
                                        menuOpen = false
                                        onAddTracksToQueue(model.tracks)
                                    }
                                )
                            }
                            StudioDropdownDivider()
                            StudioDropdownMenuItem(
                                text = "Rename",
                                leadingIcon = Icons.Rounded.Edit,
                                onClick = {
                                    menuOpen = false
                                    onRenamePlaylist(model.playlist)
                                }
                            )
                            StudioDropdownMenuItem(
                                text = "Delete",
                                leadingIcon = Icons.Rounded.DeleteOutline,
                                isDestructive = true,
                                onClick = {
                                    menuOpen = false
                                    onDeletePlaylist(model.playlist)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FolderListBody(
    folders: List<FolderGroup>,
    onSelectFolder: (FolderGroup) -> Unit,
    onScan: () -> Unit,
    onBackToLibrary: () -> Unit,
    onPlayAllFolder: (FolderGroup) -> Unit = {},
    onPlayNextFolder: (FolderGroup) -> Unit = {},
    onAddFolderToQueue: (FolderGroup) -> Unit = {},
    isLoading: Boolean = false,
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
            if (isLoading) {
                SkeletonLibraryList()
            } else {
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
            }
        } else {
            val styleCache = rememberTrackRowStyleCache()
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("folders_list")
                ) {
                    items(folders, key = { it.folderPath }, contentType = { "folder" }) { folder ->
                        var folderMenuOpen by remember { mutableStateOf(false) }
                        val onSelect = remember(folder, onSelectFolder) { { onSelectFolder(folder) } }
                        val onOpenMenu = remember { { folderMenuOpen = true } }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(styleCache.rowHeightDp)
                                .drawBehind {
                                    val y = size.height - styleCache.dividerStrokePx * 0.5f
                                    drawLine(
                                        color = styleCache.dividerColor,
                                        start = Offset(0f, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = styleCache.dividerStrokePx
                                    )
                                }
                                .clickable(onClick = onSelect)
                                .padding(start = 16.dp, end = 24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(
                                modifier = Modifier
                                    .size(44.dp)
                                    .drawBehind {
                                        val r = 10.dp.toPx()
                                        drawRoundRect(
                                            color = styleCache.iconTileBg,
                                            cornerRadius = CornerRadius(r, r)
                                        )
                                        val iconPx = 22.dp.toPx()
                                        val offset = (size.width - iconPx) * 0.5f
                                        translate(left = offset, top = offset) {
                                            with(styleCache.folderPainter) {
                                                draw(
                                                    size = Size(iconPx, iconPx),
                                                    colorFilter = styleCache.folderColorFilter
                                                )
                                            }
                                        }
                                    }
                            )
                            Column(
                                modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                BasicText(
                                    text = folder.folderName,
                                    style = styleCache.titleInactiveStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                BasicText(
                                    text = "${folder.tracks.size} song(s) • ${folder.folderPath}",
                                    style = styleCache.subtitleStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box {
                                Spacer(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .semantics {
                                            role = Role.Button
                                            contentDescription = "Folder options"
                                        }
                                        .clickable(onClick = onOpenMenu)
                                        .drawBehind {
                                            val iconPx = 24.dp.toPx()
                                            val offset = (size.width - iconPx) * 0.5f
                                            translate(left = offset, top = (size.height - iconPx) * 0.5f) {
                                                with(styleCache.moreVertPainter) {
                                                    draw(size = Size(iconPx, iconPx), colorFilter = styleCache.moreColorFilter)
                                                }
                                            }
                                        }
                                        .testTag("folder_menu_${folder.folderPath}")
                                )
                                if (folderMenuOpen) {
                                    StudioDropdownMenu(
                                        expanded = true,
                                        onDismissRequest = { folderMenuOpen = false }
                                    ) {
                                        StudioDropdownMenuItem(
                                            text = "Open",
                                            leadingIcon = Icons.Rounded.FolderOpen,
                                            onClick = {
                                                folderMenuOpen = false
                                                onSelectFolder(folder)
                                            }
                                        )
                                        StudioDropdownMenuItem(
                                            text = "Play all",
                                            leadingIcon = Icons.Rounded.PlayArrow,
                                            enabled = folder.tracks.isNotEmpty(),
                                            onClick = {
                                                folderMenuOpen = false
                                                onPlayAllFolder(folder)
                                            },
                                            modifier = Modifier.testTag("folder_menu_play_all_${folder.folderPath}")
                                        )
                                        StudioDropdownDivider()
                                        StudioDropdownMenuItem(
                                            text = "Play next",
                                            leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                            enabled = folder.tracks.isNotEmpty(),
                                            onClick = {
                                                folderMenuOpen = false
                                                onPlayNextFolder(folder)
                                            }
                                        )
                                        StudioDropdownMenuItem(
                                            text = "Add to queue",
                                            leadingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                            enabled = folder.tracks.isNotEmpty(),
                                            onClick = {
                                                folderMenuOpen = false
                                                onAddFolderToQueue(folder)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                LazyListFastScrollbar(
                    listState = listState,
                    itemCount = folders.size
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
    onPlayAllGroup: (MediaGroup) -> Unit = {},
    onPlayNextGroup: (MediaGroup) -> Unit = {},
    onAddGroupToQueue: (MediaGroup) -> Unit = {},
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState()
) {
    if (groups.isEmpty()) {
        if (isLoading) {
            SkeletonLibraryList()
            return
        }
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

    val styleCache = rememberTrackRowStyleCache()
    val artRevisionRegistry = remember(listState) { ArtRevisionRegistry() }
    val groupPainter = if (isAlbum) styleCache.albumPainter else styleCache.personPainter

    ViewportArtworkEffect(
        listState = listState,
        items = groups,
        targetPx = styleCache.targetThumbPx,
        artRevisionRegistry = artRevisionRegistry,
        uriProvider = { it.tracks.firstOrNull()?.uriString },
        albumIdProvider = { it.tracks.firstOrNull()?.albumId ?: 0L },
        lastModifiedProvider = { it.tracks.firstOrNull()?.lastModifiedMs ?: 0L },
        albumNameProvider = { it.tracks.firstOrNull()?.album ?: "" }
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(groups, key = { it.name }, contentType = { "group" }) { group ->
                val rep = group.tracks.firstOrNull()
                var groupMenuOpen by remember { mutableStateOf(false) }
                val onSelect = remember(group, onSelectGroup) { { onSelectGroup(group) } }
                val onOpenMenu = remember { { groupMenuOpen = true } }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(styleCache.rowHeightDp)
                        .drawBehind {
                            val y = size.height - styleCache.dividerStrokePx * 0.5f
                            drawLine(
                                color = styleCache.dividerColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = styleCache.dividerStrokePx
                            )
                        }
                        .clickable(onClick = onSelect)
                        .padding(start = 16.dp, end = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackRowArtworkLeaf(
                        uriString = rep?.uriString,
                        albumId = rep?.albumId ?: 0L,
                        lastModifiedMs = rep?.lastModifiedMs ?: 0L,
                        targetPx = styleCache.targetThumbPx,
                        size = 44.dp,
                        cornerRadius = 10.dp,
                        tileBgColor = styleCache.iconTileBg,
                        iconTintColor = styleCache.iconMutedTint,
                        fallbackPainter = groupPainter,
                        artRevisionRegistry = artRevisionRegistry
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        BasicText(
                            text = group.name,
                            style = styleCache.titleInactiveStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        BasicText(
                            text = "${group.tracks.size} song(s)",
                            style = styleCache.subtitleStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box {
                        Spacer(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = if (isAlbum) "Album options" else "Artist options"
                                }
                                .clickable(onClick = onOpenMenu)
                                .drawBehind {
                                    val iconPx = 24.dp.toPx()
                                    val offset = (size.width - iconPx) * 0.5f
                                    translate(left = offset, top = (size.height - iconPx) * 0.5f) {
                                        with(styleCache.moreVertPainter) {
                                            draw(size = Size(iconPx, iconPx), colorFilter = styleCache.moreColorFilter)
                                        }
                                    }
                                }
                                .testTag("group_menu_${group.name}")
                        )
                        if (groupMenuOpen) {
                            StudioDropdownMenu(
                                expanded = true,
                                onDismissRequest = { groupMenuOpen = false }
                            ) {
                                StudioDropdownMenuItem(
                                    text = "Open",
                                    leadingIcon = if (isAlbum) Icons.Rounded.Album else Icons.Rounded.Person,
                                    onClick = {
                                        groupMenuOpen = false
                                        onSelectGroup(group)
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Play all",
                                    leadingIcon = Icons.Rounded.PlayArrow,
                                    enabled = group.tracks.isNotEmpty(),
                                    onClick = {
                                        groupMenuOpen = false
                                        onPlayAllGroup(group)
                                    },
                                    modifier = Modifier.testTag("group_menu_play_all_${group.name}")
                                )
                                StudioDropdownDivider()
                                StudioDropdownMenuItem(
                                    text = "Play next",
                                    leadingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    enabled = group.tracks.isNotEmpty(),
                                    onClick = {
                                        groupMenuOpen = false
                                        onPlayNextGroup(group)
                                    }
                                )
                                StudioDropdownMenuItem(
                                    text = "Add to queue",
                                    leadingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    enabled = group.tracks.isNotEmpty(),
                                    onClick = {
                                        groupMenuOpen = false
                                        onAddGroupToQueue(group)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        LazyListFastScrollbar(
            listState = listState,
            itemCount = groups.size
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
            val styleCache = rememberTrackRowStyleCache()
            val artRevisionRegistry = remember(listState) { ArtRevisionRegistry() }

            ViewportArtworkEffect(
                listState = listState,
                items = tracks,
                targetPx = styleCache.targetThumbPx,
                artRevisionRegistry = artRevisionRegistry,
                uriProvider = { it.uriString },
                albumIdProvider = { it.albumId },
                lastModifiedProvider = { it.lastModifiedMs },
                albumNameProvider = { it.album }
            )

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
                            onRemoveFromPlaylist = onRemoveFromPlaylist,
                            styleCache = styleCache,
                            artRevisionRegistry = artRevisionRegistry
                        )
                    }
                }
                LazyListFastScrollbar(
                    listState = listState,
                    itemCount = tracks.size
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
    onDragOpenEnd: ((shouldOpen: Boolean, velocityY: Float) -> Unit)? = null,
    positionMsProvider: () -> Long = { 0L },
    positionFlow: StateFlow<Long>? = null,
    durationMs: Long = state.currentTrack?.durationMs ?: 0L,
    tempoPercent: Float = 100f,
    pitchSemitones: Float = 0f
) {
    val track = state.currentTrack ?: return
    val extras = LocalStudioThemeExtras.current
    var totalDragY by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val dspBadge = remember(tempoPercent, pitchSemitones) {
        val normalizedPitch = if (abs(pitchSemitones) < 0.005f) 0f else pitchSemitones
        "${tempoPercent.toInt()}% • ${String.format(Locale.US, "%+.2f", normalizedPitch)}"
    }
    val artistLabel = remember(track.id, track.artist) {
        "• ${track.artist.ifBlank { "<unknown artist>" }}"
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val typography = MaterialTheme.typography
    val titleStyle = remember(typography.titleMedium, extras.fontSizeScale, onSurfaceColor) {
        typography.titleMedium.copy(
            color = onSurfaceColor,
            fontSize = (14f * extras.fontSizeScale).sp,
            fontWeight = FontWeight.SemiBold
        )
    }
    val badgeStyle = remember(typography.labelSmall, extras.fontSizeScale, primaryColor) {
        typography.labelSmall.copy(
            color = primaryColor,
            fontFamily = ChakraPetchFontFamily,
            fontSize = (11.5f * extras.fontSizeScale).sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        )
    }
    val artistStyle = remember(typography.bodySmall, extras.fontSizeScale, onSurfaceVariantColor) {
        typography.bodySmall.copy(
            color = onSurfaceVariantColor,
            fontSize = (12f * extras.fontSizeScale).sp
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(extras.barBg)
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
            .navigationBarsPadding()
            .testTag("mini_player_bar")
    ) {
        MiniPlayerProgressLine(
            positionFlow = positionFlow,
            positionMsProvider = positionMsProvider,
            safeDuration = safeDuration,
            trackBgColor = extras.trackBg,
            primaryColor = primaryColor
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkBox(
                uriString = track.uriString,
                albumId = track.albumId,
                lastModifiedMs = track.lastModifiedMs,
                albumName = track.album,
                size = 40.dp,
                cornerRadius = 12.dp,
                isActive = true
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                BasicText(
                    text = track.title,
                    style = titleStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BasicText(
                        text = dspBadge,
                        style = badgeStyle,
                        maxLines = 1,
                        softWrap = false
                    )
                    BasicText(
                        text = artistLabel,
                        style = artistStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clickable(enabled = !state.isLoadingTrack, onClick = onTogglePlay)
                    .testTag("mini_player_play_pause")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .drawBehind {
                            val r = 12.dp.toPx()
                            drawRoundRect(
                                color = primaryColor,
                                cornerRadius = CornerRadius(r, r)
                            )
                        }
                ) {
                    if (state.isLoadingTrack) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressLine(
    positionFlow: StateFlow<Long>?,
    positionMsProvider: () -> Long,
    safeDuration: Long,
    trackBgColor: Color,
    primaryColor: Color
) {
    val pos = if (positionFlow != null) {
        val st by positionFlow.collectAsStateWithLifecycle()
        st
    } else {
        positionMsProvider()
    }
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .drawBehind {
                drawRect(color = trackBgColor)
                val frac = (pos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                if (frac > 0f) {
                    drawRect(
                        color = primaryColor,
                        size = Size(size.width * frac, size.height)
                    )
                }
            }
    )
}
