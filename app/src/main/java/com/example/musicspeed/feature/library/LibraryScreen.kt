package com.example.musicspeed.feature.library

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.feature.DrawerSection
import com.example.musicspeed.feature.FolderGroup
import com.example.musicspeed.feature.LibraryTab
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.MediaGroup
import com.example.musicspeed.playback.MiniPlayerState
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue

@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    onDragPlayerOpenDelta: ((Float) -> Unit)? = null,
    onDragPlayerOpenEnd: ((Boolean, Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }

    val favoriteIds by viewModel.favoriteTrackIds.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeTab by viewModel.libraryTab.collectAsStateWithLifecycle()
    val drawerSection by viewModel.drawerSection.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val recorderState by viewModel.recorderState.collectAsStateWithLifecycle()
    val trackDetailsState by viewModel.trackDetailsState.collectAsStateWithLifecycle()

    // Isolate currentTrackId so play/pause/loading state changes never recompose Library list tabs
    val currentTrackId by remember(viewModel) {
        viewModel.miniPlayerState.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val drawerMotion = remember { DrawerMotionState(initialOpen = false) }
    val activeTabState by rememberUpdatedState(activeTab)
    val extras = LocalStudioThemeExtras.current
    val animEnabled by rememberUpdatedState(settings.uiAnimationsEnabled)

    fun openDrawerSmoothly(velocityX: Float = 0f) {
        scope.launch {
            drawerMotion.settleTo(open = true, velocityX = velocityX, animate = animEnabled)
        }
    }

    fun closeDrawerSmoothly(velocityX: Float = 0f) {
        scope.launch {
            drawerMotion.settleTo(open = false, velocityX = velocityX, animate = animEnabled)
        }
    }

    var isSearchVisible by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showRecorderSheet by remember { mutableStateOf(false) }

    var selectedAlbumGroup by remember { mutableStateOf<MediaGroup?>(null) }
    var selectedArtistGroup by remember { mutableStateOf<MediaGroup?>(null) }
    var selectedFolderPath by remember { mutableStateOf<String?>(null) }
    var selectedPlaylistId by remember { mutableStateOf<Long?>(null) }
    var showingFavorites by remember { mutableStateOf(false) }

    var playlistTargetTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var deleteConfirmTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var pendingScopedDeleteTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamePlaylistTarget by remember { mutableStateOf<PlaylistEntity?>(null) }
    var deletePlaylistTarget by remember { mutableStateOf<PlaylistEntity?>(null) }

    // Per-tab preserved LazyListState scroll positions
    val songsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val playlistsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val albumsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val artistsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val otherAudioListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val foldersListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    val pagerState = rememberPagerState(
        initialPage = activeTab.ordinal,
        pageCount = { LibraryTab.entries.size }
    )
    val tabScrollState = rememberScrollState()

    // Sync pager swipe settlement -> ViewModel activeTab without triggering redundant back-scroll
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val settledTab = LibraryTab.entries[page]
                if (settledTab != activeTabState) {
                    selectedAlbumGroup = null
                    selectedArtistGroup = null
                    selectedPlaylistId = null
                    showingFavorites = false
                    viewModel.setLibraryTab(settledTab)
                }
            }
    }

    // Sync ViewModel activeTab (e.g., tab click or Drawer "Playlists") -> pager page
    LaunchedEffect(activeTab, settings.uiAnimationsEnabled) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != activeTab.ordinal) {
            if (settings.uiAnimationsEnabled) {
                pagerState.animateScrollToPage(activeTab.ordinal)
            } else {
                pagerState.scrollToPage(activeTab.ordinal)
            }
        }
        val approxTabPx = (activeTab.ordinal * 210).coerceAtLeast(0)
        if (settings.uiAnimationsEnabled) {
            tabScrollState.animateScrollTo((approxTabPx - 140).coerceAtLeast(0))
        } else {
            tabScrollState.scrollTo((approxTabPx - 140).coerceAtLeast(0))
        }
    }

    val shareTrackAction = remember(viewModel, context) {
        { track: TrackEntity ->
            val intent = viewModel.buildShareIntent(track)
            if (intent != null) {
                runCatching { context.startActivity(intent) }
            }
            Unit
        }
    }

    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importAudioFiles(uris, autoPlayFirst = true)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.importFolder(it) }
    }

    val scanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.scanDeviceMusic()
    }

    val scopedDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val track = pendingScopedDeleteTrack
        pendingScopedDeleteTrack = null
        if (result.resultCode == Activity.RESULT_OK && track != null) {
            viewModel.onScopedDeleteApproved(track)
        }
    }

    val triggerScan = remember(context, audioPermission, viewModel, scanPermissionLauncher) {
        {
            val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
            if (granted) viewModel.scanDeviceMusic() else scanPermissionLauncher.launch(audioPermission)
        }
    }

    val openImportPicker = remember(audioPickerLauncher) {
        { audioPickerLauncher.launch(arrayOf("audio/*")) }
    }

    val onAddToPlaylistAction = remember { { t: TrackEntity -> playlistTargetTrack = t } }
    val onToggleFavoriteAction = remember(viewModel) { { t: TrackEntity -> viewModel.toggleFavorite(t.id) } }
    val onShowDetailsAction = remember(viewModel) { { t: TrackEntity -> viewModel.openTrackDetails(t) } }
    val onHideTrackAction = remember(viewModel) { { t: TrackEntity -> viewModel.hideTrack(t) } }
    val onDeleteTrackAction = remember { { t: TrackEntity -> deleteConfirmTrack = t } }
    val onPlayNextAction = remember(viewModel) { { t: TrackEntity -> viewModel.playNextInQueue(t.id) } }
    val onAddToQueueAction = remember(viewModel) { { t: TrackEntity -> viewModel.addToQueue(t.id) } }

    // Automatically request focus & show keyboard ONCE when Search opens
    LaunchedEffect(isSearchVisible) {
        if (isSearchVisible) {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    BackHandler(
        enabled = drawerMotion.isVisible ||
            isSearchVisible ||
            selectedFolderPath != null ||
            selectedPlaylistId != null ||
            showingFavorites ||
            selectedAlbumGroup != null ||
            selectedArtistGroup != null ||
            drawerSection != DrawerSection.LIBRARY
    ) {
        when {
            drawerMotion.isVisible -> closeDrawerSmoothly()
            isSearchVisible -> {
                isSearchVisible = false
                viewModel.setSearchQuery("")
            }
            selectedPlaylistId != null -> selectedPlaylistId = null
            showingFavorites -> showingFavorites = false
            selectedFolderPath != null -> selectedFolderPath = null
            drawerSection != DrawerSection.LIBRARY -> viewModel.selectDrawerSection(DrawerSection.LIBRARY)
            selectedAlbumGroup != null -> selectedAlbumGroup = null
            selectedArtistGroup != null -> selectedArtistGroup = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            // Top bar
            if (isSearchVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            isSearchVisible = false
                            viewModel.setSearchQuery("")
                        },
                        modifier = Modifier.size(48.dp).testTag("close_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Close search",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    TextField(
                        value = searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text("Search songs, artists, albums...") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocusRequester)
                            .testTag("library_search_input")
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.setSearchQuery("") },
                            modifier = Modifier.size(48.dp).testTag("clear_search_button")
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .background(extras.barBg)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { openDrawerSmoothly() },
                        modifier = Modifier
                            .size(width = 56.dp, height = 52.dp)
                            .testTag("library_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "Open menu",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Text(
                        text = if (drawerSection == DrawerSection.FOLDERS) "Folders" else "Library",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = ChakraPetchFontFamily,
                            fontSize = (20f * extras.fontSizeScale).sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp)
                    )

                    IconButton(
                        onClick = { isSearchVisible = true },
                        modifier = Modifier.size(48.dp).testTag("library_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search library",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(48.dp).testTag("library_overflow_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Sort by") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showSortSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Scan device music") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    triggerScan()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Open audio files") },
                                leadingIcon = { Icon(Icons.Rounded.AudioFile, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    openImportPicker()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Audio Recorder") },
                                leadingIcon = { Icon(Icons.Rounded.Mic, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showRecorderSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Settings") },
                                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenSettings()
                                }
                            )
                        }
                    }
                }
            }

            if (isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Isolated Tab Strip: reading currentPageOffsetFraction inside LibraryTabStrip prevents
            // recomposing LibraryScreen and HorizontalPager pages during finger swipes
            if (drawerSection == DrawerSection.LIBRARY) {
                LibraryTabStrip(
                    pagerState = pagerState,
                    tabScrollState = tabScrollState,
                    onSelectTab = { index, tab ->
                        selectedAlbumGroup = null
                        selectedArtistGroup = null
                        selectedPlaylistId = null
                        showingFavorites = false
                        viewModel.setLibraryTab(tab)
                        scope.launch {
                            if (animEnabled) pagerState.animateScrollToPage(index)
                            else pagerState.scrollToPage(index)
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            // Main Body: Folders section or Smooth HorizontalPager across the 5 Library Tabs
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (drawerSection == DrawerSection.FOLDERS) {
                    val folderGroups by viewModel.folderGroups.collectAsStateWithLifecycle()
                    val activeFolder: FolderGroup? = selectedFolderPath?.let { p ->
                        folderGroups.find { it.folderPath == p }
                    }
                    if (activeFolder == null) {
                        FolderListBody(
                            folders = folderGroups,
                            onSelectFolder = { selectedFolderPath = it.folderPath },
                            onScan = triggerScan,
                            onBackToLibrary = { viewModel.selectDrawerSection(DrawerSection.LIBRARY) },
                            listState = foldersListState
                        )
                    } else {
                        DrillDownTrackList(
                            headerTitle = activeFolder.folderName,
                            tracks = activeFolder.tracks,
                            currentTrackId = currentTrackId,
                            favoriteIds = favoriteIds,
                            onBack = { selectedFolderPath = null },
                            onPlayTrack = { t ->
                                viewModel.playTrack(t, activeFolder.tracks)
                                onOpenPlayer()
                            },
                            onAddToPlaylist = onAddToPlaylistAction,
                            onToggleFavorite = onToggleFavoriteAction,
                            onShareTrack = shareTrackAction,
                            onShowDetails = onShowDetailsAction,
                            onHideTrack = onHideTrackAction,
                            onDeleteTrack = onDeleteTrackAction,
                            onPlayNext = onPlayNextAction,
                            onAddToQueue = onAddToQueueAction
                        )
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 0,
                        key = { LibraryTab.entries[it].name },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_tab_pager")
                    ) { pageIdx ->
                        when (LibraryTab.entries[pageIdx]) {
                            LibraryTab.SONGS -> {
                                val songsTracks by viewModel.songsTracks.collectAsStateWithLifecycle()
                                TrackListBody(
                                    tracks = songsTracks,
                                    currentTrackId = currentTrackId,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching songs" else "No music found",
                                    emptySubtitle = if (searchQuery.isNotBlank()) "No songs match \"$searchQuery\"" else "Scan your device or open audio files.",
                                    onPlayTrack = { t ->
                                        viewModel.playTrack(t, songsTracks)
                                        onOpenPlayer()
                                    },
                                    onAddToPlaylist = onAddToPlaylistAction,
                                    onToggleFavorite = onToggleFavoriteAction,
                                    onShareTrack = shareTrackAction,
                                    onShowDetails = onShowDetailsAction,
                                    onHideTrack = onHideTrackAction,
                                    onDeleteTrack = onDeleteTrackAction,
                                    onPlayNext = onPlayNextAction,
                                    onAddToQueue = onAddToQueueAction,
                                    onScan = triggerScan,
                                    onImport = openImportPicker,
                                    listState = songsListState
                                )
                            }

                            LibraryTab.PLAYLISTS -> {
                                val playlistUiModels by viewModel.playlistUiModels.collectAsStateWithLifecycle()
                                val favoriteTracks by viewModel.favoriteTracks.collectAsStateWithLifecycle()
                                val activePl = selectedPlaylistId?.let { id ->
                                    playlistUiModels.find { it.playlist.playlistId == id }
                                }
                                when {
                                    showingFavorites -> {
                                        DrillDownTrackList(
                                            headerTitle = "Favorites",
                                            tracks = favoriteTracks,
                                            currentTrackId = currentTrackId,
                                            favoriteIds = favoriteIds,
                                            onBack = { showingFavorites = false },
                                            onPlayTrack = { t ->
                                                viewModel.playTrack(t, favoriteTracks)
                                                onOpenPlayer()
                                            },
                                            onAddToPlaylist = onAddToPlaylistAction,
                                            onToggleFavorite = onToggleFavoriteAction,
                                            onShareTrack = shareTrackAction,
                                            onShowDetails = onShowDetailsAction,
                                            onHideTrack = onHideTrackAction,
                                            onDeleteTrack = onDeleteTrackAction,
                                            onPlayNext = onPlayNextAction,
                                            onAddToQueue = onAddToQueueAction
                                        )
                                    }
                                    activePl != null -> {
                                        DrillDownTrackList(
                                            headerTitle = activePl.playlist.name,
                                            tracks = activePl.tracks,
                                            currentTrackId = currentTrackId,
                                            favoriteIds = favoriteIds,
                                            onBack = { selectedPlaylistId = null },
                                            onPlayTrack = { t ->
                                                viewModel.playTrack(t, activePl.tracks)
                                                onOpenPlayer()
                                            },
                                            onAddToPlaylist = onAddToPlaylistAction,
                                            onToggleFavorite = onToggleFavoriteAction,
                                            onShareTrack = shareTrackAction,
                                            onShowDetails = onShowDetailsAction,
                                            onHideTrack = onHideTrackAction,
                                            onDeleteTrack = onDeleteTrackAction,
                                            onPlayNext = onPlayNextAction,
                                            onAddToQueue = onAddToQueueAction,
                                            onRemoveFromPlaylist = { track ->
                                                viewModel.removeTrackFromPlaylist(activePl.playlist.playlistId, track.id)
                                            }
                                        )
                                    }
                                    else -> {
                                        PlaylistsTabBody(
                                            playlists = playlistUiModels,
                                            favoriteTracks = favoriteTracks,
                                            onCreateNewPlaylist = { showCreatePlaylistDialog = true },
                                            onOpenFavorites = { showingFavorites = true },
                                            onOpenPlaylist = { selectedPlaylistId = it.playlist.playlistId },
                                            onRenamePlaylist = { renamePlaylistTarget = it },
                                            onDeletePlaylist = { deletePlaylistTarget = it },
                                            listState = playlistsListState
                                        )
                                    }
                                }
                            }

                            LibraryTab.ALBUMS -> {
                                val albumGroups by viewModel.albumGroups.collectAsStateWithLifecycle()
                                val group = selectedAlbumGroup
                                if (group == null) {
                                    GroupListBody(
                                        groups = albumGroups,
                                        isAlbum = true,
                                        emptyMessage = "No albums available yet.",
                                        onSelectGroup = { selectedAlbumGroup = it },
                                        onScan = triggerScan,
                                        onImport = openImportPicker,
                                        listState = albumsListState
                                    )
                                } else {
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = currentTrackId,
                                        favoriteIds = favoriteIds,
                                        onBack = { selectedAlbumGroup = null },
                                        onPlayTrack = { t ->
                                            viewModel.playTrack(t, group.tracks)
                                            onOpenPlayer()
                                        },
                                        onAddToPlaylist = onAddToPlaylistAction,
                                        onToggleFavorite = onToggleFavoriteAction,
                                        onShareTrack = shareTrackAction,
                                        onShowDetails = onShowDetailsAction,
                                        onHideTrack = onHideTrackAction,
                                        onDeleteTrack = onDeleteTrackAction,
                                        onPlayNext = onPlayNextAction,
                                        onAddToQueue = onAddToQueueAction
                                    )
                                }
                            }

                            LibraryTab.ARTISTS -> {
                                val artistGroups by viewModel.artistGroups.collectAsStateWithLifecycle()
                                val group = selectedArtistGroup
                                if (group == null) {
                                    GroupListBody(
                                        groups = artistGroups,
                                        isAlbum = false,
                                        emptyMessage = "No artists available yet.",
                                        onSelectGroup = { selectedArtistGroup = it },
                                        onScan = triggerScan,
                                        onImport = openImportPicker,
                                        listState = artistsListState
                                    )
                                } else {
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = currentTrackId,
                                        favoriteIds = favoriteIds,
                                        onBack = { selectedArtistGroup = null },
                                        onPlayTrack = { t ->
                                            viewModel.playTrack(t, group.tracks)
                                            onOpenPlayer()
                                        },
                                        onAddToPlaylist = onAddToPlaylistAction,
                                        onToggleFavorite = onToggleFavoriteAction,
                                        onShareTrack = shareTrackAction,
                                        onShowDetails = onShowDetailsAction,
                                        onHideTrack = onHideTrackAction,
                                        onDeleteTrack = onDeleteTrackAction,
                                        onPlayNext = onPlayNextAction,
                                        onAddToQueue = onAddToQueueAction
                                    )
                                }
                            }

                            LibraryTab.OTHER_AUDIO -> {
                                val otherAudioTracks by viewModel.otherAudioTracks.collectAsStateWithLifecycle()
                                TrackListBody(
                                    tracks = otherAudioTracks,
                                    currentTrackId = currentTrackId,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching audio" else "No other audio files",
                                    emptySubtitle = "Recordings, voice clips, and other audio appear here.",
                                    onPlayTrack = { t ->
                                        viewModel.playTrack(t, otherAudioTracks)
                                        onOpenPlayer()
                                    },
                                    onAddToPlaylist = onAddToPlaylistAction,
                                    onToggleFavorite = onToggleFavoriteAction,
                                    onShareTrack = shareTrackAction,
                                    onShowDetails = onShowDetailsAction,
                                    onHideTrack = onHideTrackAction,
                                    onDeleteTrack = onDeleteTrackAction,
                                    onPlayNext = onPlayNextAction,
                                    onAddToQueue = onAddToQueueAction,
                                    onScan = triggerScan,
                                    onImport = openImportPicker,
                                    listState = otherAudioListState
                                )
                            }
                        }
                    }
                }
            }

            LibraryMiniPlayerSection(
                viewModel = viewModel,
                onOpenPlayer = onOpenPlayer,
                onDragPlayerOpenDelta = onDragPlayerOpenDelta,
                onDragPlayerOpenEnd = onDragPlayerOpenEnd
            )
        }

        // Responsive 48dp left-edge hot-zone when drawer is closed (strictly below top bar & above mini-player):
        // captures even a short/casual rightward flick ahead of HorizontalPager while letting taps & vertical scrolls pass through.
        if (!drawerMotion.isVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 62.dp, bottom = 72.dp)
                    .fillMaxHeight()
                    .width(48.dp)
                    .pointerInput(Unit) {
                        val touchSlop = viewConfiguration.touchSlop * 0.25f
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            velocityTracker.resetTracking()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var totalDx = 0f
                            var totalDy = 0f
                            var locked = false
                            var pointerId = down.id

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                pointerId = change.id

                                if (!change.pressed) {
                                    val velX = velocityTracker.calculateVelocity().x
                                    if (locked) {
                                        if (totalDx > 24f || drawerMotion.currentProgress() > 0.045f || velX > 120f) {
                                            openDrawerSmoothly(velX)
                                        } else {
                                            closeDrawerSmoothly(velX)
                                        }
                                    } else if (totalDx > 20f && totalDx > abs(totalDy) * 1.1f) {
                                        openDrawerSmoothly(velX.coerceAtLeast(300f))
                                    }
                                    break
                                }

                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y

                                if (!locked) {
                                    if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                        if (totalDx > 0f && totalDx > abs(totalDy) * 0.75f) {
                                            locked = true
                                            change.consume()
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            drawerMotion.setDragAccumulated(totalDx)
                                        } else {
                                            break
                                        }
                                    }
                                } else {
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    drawerMotion.setDragAccumulated(totalDx)
                                }
                            }
                        }
                    }
                    .testTag("drawer_left_edge_swipe_zone")
            )
        }

        // Left-Side Full-Height Navigation Drawer overlay (mounted only when visible; animated in draw/layer phase)
        if (drawerMotion.isVisible) {
            val drawerTrack by remember(viewModel) {
                viewModel.miniPlayerState.map { it.currentTrack }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = null)
            HalfScreenNavigationOverlay(
                visible = true,
                progressProvider = drawerMotion::currentProgress,
                selectedSection = drawerSection,
                miniPlayer = MiniPlayerState(currentTrack = drawerTrack),
                onDismiss = { closeDrawerSmoothly() },
                onDragDelta = { dx -> drawerMotion.updateDragDelta(dx) },
                onDragEnd = { velX ->
                    if (velX < -220f || drawerMotion.currentProgress() < 0.84f) {
                        closeDrawerSmoothly(velX)
                    } else {
                        openDrawerSmoothly(velX)
                    }
                },
                onDrawerWidthMeasured = { measuredW ->
                    drawerMotion.drawerWidthPx = measuredW
                },
                onSelectSection = { sec ->
                    selectedFolderPath = null
                    selectedPlaylistId = null
                    showingFavorites = false
                    viewModel.selectDrawerSection(sec)
                },
                onOpenRecorder = { showRecorderSheet = true },
                onOpenAudioPicker = openImportPicker,
                onScanDevice = triggerScan,
                onAddFolder = { folderPickerLauncher.launch(null) },
                onOpenSettings = onOpenSettings,
                onOpenPlayer = onOpenPlayer,
                onTogglePlay = viewModel.coordinator::togglePlayPause
            )
        }
    }

    if (showSortSheet) {
        SortOrderSheet(
            selectedOrder = settings.sortOrder,
            onSelectOrder = viewModel::setSortOrder,
            onDismiss = { showSortSheet = false }
        )
    }

    if (showRecorderSheet) {
        AudioRecorderSheet(
            recorderState = recorderState,
            onStartRecording = viewModel::startRecording,
            onPauseRecording = viewModel::pauseRecording,
            onResumeRecording = viewModel::resumeRecording,
            onStopAndSave = { openInPlayer -> viewModel.stopAndSaveRecording(openInPlayer) },
            onDiscard = viewModel::discardRecording,
            onClearError = viewModel::clearRecorderError,
            onDismiss = { showRecorderSheet = false }
        )
    }

    playlistTargetTrack?.let { target ->
        val playlistsForSheet by viewModel.playlistUiModels.collectAsStateWithLifecycle()
        AddToPlaylistSheet(
            track = target,
            isFavorite = target.id in favoriteIds,
            playlists = playlistsForSheet,
            onAddToFavorites = { viewModel.addTrackToFavorites(target.id) },
            onSelectPlaylist = { pl ->
                viewModel.addTrackToPlaylist(pl.playlist.playlistId, pl.playlist.name, target.id)
            },
            onCreateNewPlaylist = { name -> viewModel.createPlaylist(name, target.id) },
            onDismiss = { playlistTargetTrack = null }
        )
    }

    trackDetailsState?.let { details ->
        TrackDetailsDialog(
            state = details,
            onDismiss = viewModel::dismissTrackDetails
        )
    }

    deleteConfirmTrack?.let { target ->
        DeleteTrackConfirmationDialog(
            track = target,
            onConfirmDelete = {
                deleteConfirmTrack = null
                viewModel.deleteTrackFromDevice(target) { pendingIntent ->
                    pendingScopedDeleteTrack = target
                    scopedDeleteLauncher.launch(
                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    )
                }
            },
            onDismiss = { deleteConfirmTrack = null }
        )
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = "Create New Playlist",
            initialName = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    renamePlaylistTarget?.let { target ->
        PlaylistNameDialog(
            title = "Rename Playlist",
            initialName = target.name,
            confirmLabel = "Save",
            onConfirm = { name ->
                viewModel.renamePlaylist(target.playlistId, name)
                renamePlaylistTarget = null
            },
            onDismiss = { renamePlaylistTarget = null }
        )
    }

    deletePlaylistTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletePlaylistTarget = null },
            title = { Text("Delete Playlist?") },
            text = { Text("Delete \"${target.name}\"? Audio files on your device will not be removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deletePlaylist(target.playlistId)
                        if (selectedPlaylistId == target.playlistId) selectedPlaylistId = null
                        deletePlaylistTarget = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePlaylistTarget = null }) { Text("Cancel") }
            }
        )
    }
}

private val TabIndicatorShape = RoundedCornerShape(3.dp)

@Composable
private fun LibraryTabStrip(
    pagerState: PagerState,
    tabScrollState: androidx.compose.foundation.ScrollState,
    onSelectTab: (Int, LibraryTab) -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
    val extras = LocalStudioThemeExtras.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extras.barBg)
            .horizontalScroll(tabScrollState)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LibraryTab.entries.forEachIndexed { index, tab ->
            val selectionFraction by remember(pagerState, index) {
                derivedStateOf {
                    val distance = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) - index).absoluteValue
                    (1f - distance).coerceIn(0f, 1f)
                }
            }
            val selected = selectionFraction > 0.5f
            val displayLabel = if (tab == LibraryTab.OTHER_AUDIO) "Other" else tab.label

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .defaultMinSize(minWidth = 70.dp, minHeight = 48.dp)
                    .clickable { onSelectTab(index, tab) }
                    .padding(horizontal = 10.dp)
                    .testTag("tab_${tab.name.lowercase()}")
            ) {
                Box(modifier = Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = ChakraPetchFontFamily,
                            fontSize = (14.5f * extras.fontSizeScale).sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = lerp(inactiveColor, primaryColor, selectionFraction),
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(3.dp)
                        .graphicsLayer {
                            scaleX = selectionFraction
                            alpha = selectionFraction
                        }
                        .background(
                            color = primaryColor,
                            shape = TabIndicatorShape
                        )
                )
            }
        }
    }
}

@Composable
private fun LibraryMiniPlayerSection(
    viewModel: MainViewModel,
    onOpenPlayer: () -> Unit,
    onDragPlayerOpenDelta: ((Float) -> Unit)?,
    onDragPlayerOpenEnd: ((Boolean, Float) -> Unit)?
) {
    val miniPlayer by viewModel.miniPlayerState.collectAsStateWithLifecycle()
    val positionState = viewModel.playerPositionMs.collectAsStateWithLifecycle()
    val dspPair by remember(viewModel) {
        viewModel.playerState
            .map { Triple(it.durationMs, it.dspState.tempoPercent, it.dspState.pitchSemitones) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = Triple(0L, 100f, 0f))

    miniPlayer.loadError?.let { err ->
        Surface(
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = viewModel.coordinator::clearLoadError) { Text("Dismiss") }
            }
        }
    }

    if (miniPlayer.currentTrack != null) {
        MiniPlayerStrip(
            state = miniPlayer,
            onOpenPlayer = onOpenPlayer,
            onTogglePlay = viewModel.coordinator::togglePlayPause,
            onDragOpenDelta = onDragPlayerOpenDelta,
            onDragOpenEnd = onDragPlayerOpenEnd,
            positionMsProvider = { positionState.value },
            durationMs = dspPair.first,
            tempoPercent = dspPair.second,
            pitchSemitones = dspPair.third
        )
    } else {
        Spacer(modifier = Modifier.navigationBarsPadding())
    }
}
