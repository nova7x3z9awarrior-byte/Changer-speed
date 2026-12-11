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
import androidx.compose.foundation.text.BasicText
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
import com.example.musicspeed.core.ui.StudioDropdownMenu
import com.example.musicspeed.core.ui.StudioDropdownMenuItem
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
import kotlinx.coroutines.Job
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
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isLibraryLoading by viewModel.isLibraryLoading.collectAsStateWithLifecycle()
    val trackDetailsState by viewModel.trackDetailsState.collectAsStateWithLifecycle()

    // Isolate currentTrackId so play/pause/loading state changes never recompose Library list tabs
    val currentTrackId by remember(viewModel) {
        viewModel.miniPlayerState.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val drawerMotion = remember { DrawerMotionState(initialOpen = false) }
    var drawerSettleJob by remember { mutableStateOf<Job?>(null) }
    var isEdgeDragActive by remember { mutableStateOf(false) }
    val activeTabState by rememberUpdatedState(activeTab)
    val extras = LocalStudioThemeExtras.current
    val animEnabled by rememberUpdatedState(extras.uiAnimationsEnabled)
    val showSkeletonLoading = isLibraryLoading && searchQuery.isBlank()

    fun openDrawerSmoothly(velocityX: Float = 0f) {
        drawerSettleJob?.cancel()
        drawerSettleJob = scope.launch {
            drawerMotion.settleTo(open = true, velocityX = velocityX, animate = animEnabled)
        }
    }

    fun closeDrawerSmoothly(velocityX: Float = 0f) {
        drawerSettleJob?.cancel()
        drawerSettleJob = scope.launch {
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
    LaunchedEffect(activeTab, extras.uiAnimationsEnabled) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != activeTab.ordinal) {
            if (extras.uiAnimationsEnabled) {
                pagerState.animateScrollToPage(activeTab.ordinal)
            } else {
                pagerState.scrollToPage(activeTab.ordinal)
            }
        }
        val approxTabPx = (activeTab.ordinal * 210).coerceAtLeast(0)
        if (extras.uiAnimationsEnabled) {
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
    val onPlayAllTracksAction = remember(viewModel, onOpenPlayer) {
        { list: List<TrackEntity> ->
            if (list.isNotEmpty()) {
                viewModel.playTracksList(list)
                onOpenPlayer()
            }
        }
    }
    val onPlayNextTracksAction = remember(viewModel) { { list: List<TrackEntity> -> viewModel.playNextTracks(list) } }
    val onAddTracksToQueueAction = remember(viewModel) { { list: List<TrackEntity> -> viewModel.addTracksToQueue(list) } }
    val onPlayAllFolderAction = remember(onPlayAllTracksAction) { { f: FolderGroup -> onPlayAllTracksAction(f.tracks) } }
    val onPlayNextFolderAction = remember(onPlayNextTracksAction) { { f: FolderGroup -> onPlayNextTracksAction(f.tracks) } }
    val onAddFolderToQueueAction = remember(onAddTracksToQueueAction) { { f: FolderGroup -> onAddTracksToQueueAction(f.tracks) } }
    val onPlayAllGroupAction = remember(onPlayAllTracksAction) { { g: MediaGroup -> onPlayAllTracksAction(g.tracks) } }
    val onPlayNextGroupAction = remember(onPlayNextTracksAction) { { g: MediaGroup -> onPlayNextTracksAction(g.tracks) } }
    val onAddGroupToQueueAction = remember(onAddTracksToQueueAction) { { g: MediaGroup -> onAddTracksToQueueAction(g.tracks) } }
    val onSelectFolderAction = remember { { f: FolderGroup -> selectedFolderPath = f.folderPath } }
    val onBackToLibraryAction = remember(viewModel) { { viewModel.selectDrawerSection(DrawerSection.LIBRARY) } }
    val onClearSelectedFolderAction = remember { { selectedFolderPath = null } }
    val onCreateNewPlaylistAction = remember { { showCreatePlaylistDialog = true } }
    val onOpenFavoritesAction = remember { { showingFavorites = true } }
    val onOpenPlaylistAction = remember { { m: com.example.musicspeed.feature.PlaylistUiModel -> selectedPlaylistId = m.playlist.playlistId } }
    val onRenamePlaylistAction = remember { { p: PlaylistEntity -> renamePlaylistTarget = p } }
    val onDeletePlaylistAction = remember { { p: PlaylistEntity -> deletePlaylistTarget = p } }
    val onClearFavoritesAction = remember { { showingFavorites = false } }
    val onClearPlaylistAction = remember { { selectedPlaylistId = null } }
    val onSelectAlbumAction = remember { { g: MediaGroup -> selectedAlbumGroup = g } }
    val onClearAlbumAction = remember { { selectedAlbumGroup = null } }
    val onSelectArtistAction = remember { { g: MediaGroup -> selectedArtistGroup = g } }
    val onClearArtistAction = remember { { selectedArtistGroup = null } }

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
                        StudioDropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            StudioDropdownMenuItem(
                                text = "Sort by",
                                leadingIcon = Icons.AutoMirrored.Rounded.Sort,
                                onClick = {
                                    showOverflowMenu = false
                                    showSortSheet = true
                                }
                            )
                            StudioDropdownMenuItem(
                                text = "Scan device music",
                                leadingIcon = Icons.Rounded.Refresh,
                                onClick = {
                                    showOverflowMenu = false
                                    triggerScan()
                                }
                            )
                            StudioDropdownMenuItem(
                                text = "Open audio files",
                                leadingIcon = Icons.Rounded.AudioFile,
                                onClick = {
                                    showOverflowMenu = false
                                    openImportPicker()
                                }
                            )
                            StudioDropdownMenuItem(
                                text = "Audio Recorder",
                                leadingIcon = Icons.Rounded.Mic,
                                onClick = {
                                    showOverflowMenu = false
                                    showRecorderSheet = true
                                }
                            )
                            StudioDropdownMenuItem(
                                text = "Settings",
                                leadingIcon = Icons.Rounded.Settings,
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
                            onSelectFolder = onSelectFolderAction,
                            onScan = triggerScan,
                            onBackToLibrary = onBackToLibraryAction,
                            onPlayAllFolder = onPlayAllFolderAction,
                            onPlayNextFolder = onPlayNextFolderAction,
                            onAddFolderToQueue = onAddFolderToQueueAction,
                            isLoading = showSkeletonLoading,
                            listState = foldersListState
                        )
                    } else {
                        val activeFolderTracksState by rememberUpdatedState(activeFolder.tracks)
                        val playFolderTrack = remember(viewModel, onOpenPlayer) {
                            { t: TrackEntity ->
                                viewModel.playTrack(t, activeFolderTracksState)
                                onOpenPlayer()
                            }
                        }
                        DrillDownTrackList(
                            headerTitle = activeFolder.folderName,
                            tracks = activeFolder.tracks,
                            currentTrackId = currentTrackId,
                            favoriteIds = favoriteIds,
                            onBack = onClearSelectedFolderAction,
                            onPlayTrack = playFolderTrack,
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
                        beyondViewportPageCount = 1,
                        key = { LibraryTab.entries[it].name },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_tab_pager")
                    ) { pageIdx ->
                        when (LibraryTab.entries[pageIdx]) {
                            LibraryTab.SONGS -> {
                                val songsTracks by viewModel.songsTracks.collectAsStateWithLifecycle()
                                val currentSongsState by rememberUpdatedState(songsTracks)
                                val playSongTrack = remember(viewModel, onOpenPlayer) {
                                    { t: TrackEntity ->
                                        viewModel.playTrack(t, currentSongsState)
                                        onOpenPlayer()
                                    }
                                }
                                TrackListBody(
                                    tracks = songsTracks,
                                    currentTrackId = currentTrackId,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching songs" else "No music found",
                                    emptySubtitle = if (searchQuery.isNotBlank()) "No songs match \"$searchQuery\"" else "Scan your device or open audio files.",
                                    onPlayTrack = playSongTrack,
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
                                    isLoading = showSkeletonLoading,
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
                                        val currentFavsState by rememberUpdatedState(favoriteTracks)
                                        val playFavTrack = remember(viewModel, onOpenPlayer) {
                                            { t: TrackEntity ->
                                                viewModel.playTrack(t, currentFavsState)
                                                onOpenPlayer()
                                            }
                                        }
                                        DrillDownTrackList(
                                            headerTitle = "Favorites",
                                            tracks = favoriteTracks,
                                            currentTrackId = currentTrackId,
                                            favoriteIds = favoriteIds,
                                            onBack = onClearFavoritesAction,
                                            onPlayTrack = playFavTrack,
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
                                        val currentPlTracksState by rememberUpdatedState(activePl.tracks)
                                        val currentPlIdState by rememberUpdatedState(activePl.playlist.playlistId)
                                        val playPlTrack = remember(viewModel, onOpenPlayer) {
                                            { t: TrackEntity ->
                                                viewModel.playTrack(t, currentPlTracksState)
                                                onOpenPlayer()
                                            }
                                        }
                                        val removePlTrack = remember(viewModel) {
                                            { track: TrackEntity ->
                                                viewModel.removeTrackFromPlaylist(currentPlIdState, track.id)
                                            }
                                        }
                                        DrillDownTrackList(
                                            headerTitle = activePl.playlist.name,
                                            tracks = activePl.tracks,
                                            currentTrackId = currentTrackId,
                                            favoriteIds = favoriteIds,
                                            onBack = onClearPlaylistAction,
                                            onPlayTrack = playPlTrack,
                                            onAddToPlaylist = onAddToPlaylistAction,
                                            onToggleFavorite = onToggleFavoriteAction,
                                            onShareTrack = shareTrackAction,
                                            onShowDetails = onShowDetailsAction,
                                            onHideTrack = onHideTrackAction,
                                            onDeleteTrack = onDeleteTrackAction,
                                            onPlayNext = onPlayNextAction,
                                            onAddToQueue = onAddToQueueAction,
                                            onRemoveFromPlaylist = removePlTrack
                                        )
                                    }
                                    else -> {
                                        PlaylistsTabBody(
                                            playlists = playlistUiModels,
                                            favoriteTracks = favoriteTracks,
                                            onCreateNewPlaylist = onCreateNewPlaylistAction,
                                            onOpenFavorites = onOpenFavoritesAction,
                                            onOpenPlaylist = onOpenPlaylistAction,
                                            onRenamePlaylist = onRenamePlaylistAction,
                                            onDeletePlaylist = onDeletePlaylistAction,
                                            onPlayAllTracks = onPlayAllTracksAction,
                                            onPlayNextTracks = onPlayNextTracksAction,
                                            onAddTracksToQueue = onAddTracksToQueueAction,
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
                                        onSelectGroup = onSelectAlbumAction,
                                        onScan = triggerScan,
                                        onImport = openImportPicker,
                                        onPlayAllGroup = onPlayAllGroupAction,
                                        onPlayNextGroup = onPlayNextGroupAction,
                                        onAddGroupToQueue = onAddGroupToQueueAction,
                                        isLoading = showSkeletonLoading,
                                        listState = albumsListState
                                    )
                                } else {
                                    val albumTracksState by rememberUpdatedState(group.tracks)
                                    val playAlbumTrack = remember(viewModel, onOpenPlayer) {
                                        { t: TrackEntity ->
                                            viewModel.playTrack(t, albumTracksState)
                                            onOpenPlayer()
                                        }
                                    }
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = currentTrackId,
                                        favoriteIds = favoriteIds,
                                        onBack = onClearAlbumAction,
                                        onPlayTrack = playAlbumTrack,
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
                                        onSelectGroup = onSelectArtistAction,
                                        onScan = triggerScan,
                                        onImport = openImportPicker,
                                        onPlayAllGroup = onPlayAllGroupAction,
                                        onPlayNextGroup = onPlayNextGroupAction,
                                        onAddGroupToQueue = onAddGroupToQueueAction,
                                        isLoading = showSkeletonLoading,
                                        listState = artistsListState
                                    )
                                } else {
                                    val artistTracksState by rememberUpdatedState(group.tracks)
                                    val playArtistTrack = remember(viewModel, onOpenPlayer) {
                                        { t: TrackEntity ->
                                            viewModel.playTrack(t, artistTracksState)
                                            onOpenPlayer()
                                        }
                                    }
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = currentTrackId,
                                        favoriteIds = favoriteIds,
                                        onBack = onClearArtistAction,
                                        onPlayTrack = playArtistTrack,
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
                                val otherTracksState by rememberUpdatedState(otherAudioTracks)
                                val playOtherTrack = remember(viewModel, onOpenPlayer) {
                                    { t: TrackEntity ->
                                        viewModel.playTrack(t, otherTracksState)
                                        onOpenPlayer()
                                    }
                                }
                                TrackListBody(
                                    tracks = otherAudioTracks,
                                    currentTrackId = currentTrackId,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching audio" else "No other audio files",
                                    emptySubtitle = "Recordings, voice clips, and other audio appear here.",
                                    onPlayTrack = playOtherTrack,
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
                                    isLoading = showSkeletonLoading,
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

        // Responsive 56dp left-edge hot-zone when drawer is closed (strictly below top bar & above mini-player).
        // Keeping this mounted while isEdgeDragActive prevents pointerInput cancellation when drawerMotion.isVisible flips true mid-drag!
        if (!drawerMotion.isVisible || isEdgeDragActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 62.dp, bottom = 72.dp)
                    .fillMaxHeight()
                    .width(56.dp)
                    .pointerInput(Unit) {
                        val touchSlop = (viewConfiguration.touchSlop * 0.40f).coerceAtLeast(5f)
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            try {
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
                                            if (totalDx > 16f || drawerMotion.currentProgress() > 0.03f || velX > 85f) {
                                                openDrawerSmoothly(velX.coerceAtLeast(450f))
                                            } else {
                                                closeDrawerSmoothly(velX)
                                            }
                                        } else if (totalDx > 16f && totalDx > abs(totalDy) * 1.1f) {
                                            openDrawerSmoothly(velX.coerceAtLeast(450f))
                                        }
                                        break
                                    }

                                    val delta = change.positionChange()
                                    totalDx += delta.x
                                    totalDy += delta.y

                                    if (!locked) {
                                        if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                            if (totalDx > 0f && totalDx > abs(totalDy) * 1.1f) {
                                                locked = true
                                                isEdgeDragActive = true
                                                drawerSettleJob?.cancel()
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
                            } finally {
                                isEdgeDragActive = false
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
        val selectedSortOrder by remember(viewModel) {
            viewModel.settings.map { it.sortOrder }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = com.example.musicspeed.domain.model.SortOrder.MODIFIED_NEWEST)
        SortOrderSheet(
            selectedOrder = selectedSortOrder,
            onSelectOrder = viewModel::setSortOrder,
            onDismiss = { showSortSheet = false }
        )
    }

    if (showRecorderSheet) {
        val recorderState by viewModel.recorderState.collectAsStateWithLifecycle()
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
    val titleSmall = MaterialTheme.typography.titleSmall
    val activeStyle = remember(titleSmall, extras.fontSizeScale, primaryColor) {
        titleSmall.copy(
            color = primaryColor,
            fontFamily = ChakraPetchFontFamily,
            fontSize = (14.5f * extras.fontSizeScale).sp,
            fontWeight = FontWeight.SemiBold
        )
    }
    val inactiveStyle = remember(titleSmall, extras.fontSizeScale, inactiveColor) {
        titleSmall.copy(
            color = inactiveColor,
            fontFamily = ChakraPetchFontFamily,
            fontSize = (14.5f * extras.fontSizeScale).sp,
            fontWeight = FontWeight.Medium
        )
    }
    val activeTabIndex by remember(pagerState) {
        derivedStateOf {
            val offset = pagerState.currentPageOffsetFraction
            if (abs(offset) >= 0.5f) {
                (pagerState.currentPage + if (offset > 0f) 1 else -1).coerceIn(0, LibraryTab.entries.lastIndex)
            } else {
                pagerState.currentPage
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extras.barBg)
            .horizontalScroll(tabScrollState)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LibraryTab.entries.forEachIndexed { index, tab ->
            val selected = activeTabIndex == index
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
                    BasicText(
                        text = displayLabel,
                        style = if (selected) activeStyle else inactiveStyle,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(3.dp)
                        .graphicsLayer {
                            val distance = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) - index).absoluteValue
                            val f = (1f - distance).coerceIn(0f, 1f)
                            scaleX = f
                            alpha = f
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
