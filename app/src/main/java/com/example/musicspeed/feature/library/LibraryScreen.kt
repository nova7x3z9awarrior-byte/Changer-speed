package com.example.musicspeed.feature.library

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.feature.DrawerSection
import com.example.musicspeed.feature.FolderGroup
import com.example.musicspeed.feature.LibraryTab
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.MediaGroup
import kotlinx.coroutines.launch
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

    val songsTracks by viewModel.songsTracks.collectAsState()
    val otherAudioTracks by viewModel.otherAudioTracks.collectAsState()
    val albumGroups by viewModel.albumGroups.collectAsState()
    val artistGroups by viewModel.artistGroups.collectAsState()
    val folderGroups by viewModel.folderGroups.collectAsState()
    val playlistUiModels by viewModel.playlistUiModels.collectAsState()
    val favoriteTracks by viewModel.favoriteTracks.collectAsState()
    val favoriteIds by viewModel.favoriteTrackIds.collectAsState()

    val searchQuery by viewModel.searchQuery.collectAsState()
    val activeTab by viewModel.libraryTab.collectAsState()
    val drawerSection by viewModel.drawerSection.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val miniPlayer by viewModel.miniPlayerState.collectAsState()
    val recorderState by viewModel.recorderState.collectAsState()
    val trackDetailsState by viewModel.trackDetailsState.collectAsState()

    // Physics-driven continuous drawer state (0f = closed, 1f = open)
    val drawerProgress = remember { Animatable(0f) }
    var drawerWidthPx by remember { mutableFloatStateOf(720f) }
    val isDrawerOpen by remember { derivedStateOf { drawerProgress.value > 0.02f } }

    fun openDrawerSmoothly(velocityX: Float = 0f) {
        scope.launch {
            val initVel = (velocityX / drawerWidthPx.coerceAtLeast(300f)).coerceIn(-5f, 5f)
            drawerProgress.animateTo(
                targetValue = 1f,
                initialVelocity = initVel,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    fun closeDrawerSmoothly(velocityX: Float = 0f) {
        scope.launch {
            val initVel = (velocityX / drawerWidthPx.coerceAtLeast(300f)).coerceIn(-5f, 5f)
            drawerProgress.animateTo(
                targetValue = 0f,
                initialVelocity = initVel,
                animationSpec = spring(
                    dampingRatio = 0.90f,
                    stiffness = Spring.StiffnessMedium
                )
            )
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

    // Sync pager swipe -> ViewModel activeTab cleanly
    LaunchedEffect(pagerState.settledPage) {
        val settledTab = LibraryTab.entries[pagerState.settledPage]
        if (settledTab != activeTab) {
            selectedAlbumGroup = null
            selectedArtistGroup = null
            selectedPlaylistId = null
            showingFavorites = false
            viewModel.setLibraryTab(settledTab)
        }
    }

    // Sync ViewModel activeTab (e.g., tab click or Drawer "Playlists") -> pager page
    LaunchedEffect(activeTab) {
        if (pagerState.currentPage != activeTab.ordinal) {
            pagerState.animateScrollToPage(activeTab.ordinal)
        }
        // Keep selected tab centered in scrollable tab strip
        val approxTabPx = (activeTab.ordinal * 210).coerceAtLeast(0)
        tabScrollState.animateScrollTo((approxTabPx - 140).coerceAtLeast(0))
    }

    fun shareTrack(track: TrackEntity) {
        val intent = viewModel.buildShareIntent(track)
        if (intent != null) {
            runCatching { context.startActivity(intent) }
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

    fun triggerScan() {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.scanDeviceMusic() else scanPermissionLauncher.launch(audioPermission)
    }

    // Automatically request focus & show keyboard ONCE when Search opens
    LaunchedEffect(isSearchVisible) {
        if (isSearchVisible) {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    BackHandler(
        enabled = isDrawerOpen ||
            isSearchVisible ||
            selectedFolderPath != null ||
            selectedPlaylistId != null ||
            showingFavorites ||
            selectedAlbumGroup != null ||
            selectedArtistGroup != null ||
            drawerSection != DrawerSection.LIBRARY
    ) {
        when {
            isDrawerOpen -> closeDrawerSmoothly()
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
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { openDrawerSmoothly() },
                        modifier = Modifier.size(48.dp).testTag("library_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "Open menu",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Text(
                        text = if (drawerSection == DrawerSection.FOLDERS) "Folders" else "Library",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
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
                                    audioPickerLauncher.launch(arrayOf("audio/*"))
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

            // Tab Strip (Songs | Playlists | Albums | Artists | Other audio) synchronized bidirectionally with HorizontalPager
            if (drawerSection == DrawerSection.LIBRARY) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val inactiveColor = MaterialTheme.colorScheme.onBackground

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(tabScrollState)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LibraryTab.entries.forEachIndexed { index, tab ->
                        val distance = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) - index).absoluteValue
                        val selectionFraction = (1f - distance).coerceIn(0f, 1f)
                        val selected = selectionFraction > 0.5f

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 76.dp, minHeight = 48.dp)
                                .clickable {
                                    selectedAlbumGroup = null
                                    selectedArtistGroup = null
                                    selectedPlaylistId = null
                                    showingFavorites = false
                                    viewModel.setLibraryTab(tab)
                                    scope.launch {
                                        pagerState.animateScrollToPage(index)
                                    }
                                }
                                .padding(horizontal = 10.dp)
                                .testTag("tab_${tab.name.lowercase()}")
                        ) {
                            Box(modifier = Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                    ),
                                    color = lerp(inactiveColor, primaryColor, selectionFraction),
                                    maxLines = 1
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width((36f * selectionFraction).dp)
                                    .height(3.dp)
                                    .background(
                                        color = primaryColor.copy(alpha = selectionFraction),
                                        shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                                    )
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            // Main Body: Folders section or Smooth HorizontalPager across the 5 Library Tabs
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (drawerSection == DrawerSection.FOLDERS) {
                    val activeFolder: FolderGroup? = selectedFolderPath?.let { p ->
                        folderGroups.find { it.folderPath == p }
                    }
                    if (activeFolder == null) {
                        FolderListBody(
                            folders = folderGroups,
                            onSelectFolder = { selectedFolderPath = it.folderPath },
                            onScan = ::triggerScan,
                            onBackToLibrary = { viewModel.selectDrawerSection(DrawerSection.LIBRARY) },
                            listState = foldersListState
                        )
                    } else {
                        DrillDownTrackList(
                            headerTitle = activeFolder.folderName,
                            tracks = activeFolder.tracks,
                            currentTrackId = miniPlayer.currentTrack?.id,
                            favoriteIds = favoriteIds,
                            onBack = { selectedFolderPath = null },
                            onPlayTrack = { t ->
                                viewModel.playTrack(t, activeFolder.tracks)
                                onOpenPlayer()
                            },
                            onAddToPlaylist = { playlistTargetTrack = it },
                            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                            onShareTrack = ::shareTrack,
                            onShowDetails = { viewModel.openTrackDetails(it) },
                            onHideTrack = { viewModel.hideTrack(it) },
                            onDeleteTrack = { deleteConfirmTrack = it },
                            onPlayNext = { viewModel.playNextInQueue(it.id) },
                            onAddToQueue = { viewModel.addToQueue(it.id) }
                        )
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_tab_pager")
                    ) { pageIdx ->
                        when (LibraryTab.entries[pageIdx]) {
                            LibraryTab.SONGS -> {
                                TrackListBody(
                                    tracks = songsTracks,
                                    currentTrackId = miniPlayer.currentTrack?.id,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching songs" else "No music found",
                                    emptySubtitle = if (searchQuery.isNotBlank()) "No songs match \"$searchQuery\"" else "Scan your device or open audio files.",
                                    onPlayTrack = { t ->
                                        viewModel.playTrack(t, songsTracks)
                                        onOpenPlayer()
                                    },
                                    onAddToPlaylist = { playlistTargetTrack = it },
                                    onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                    onShareTrack = ::shareTrack,
                                    onShowDetails = { viewModel.openTrackDetails(it) },
                                    onHideTrack = { viewModel.hideTrack(it) },
                                    onDeleteTrack = { deleteConfirmTrack = it },
                                    onPlayNext = { viewModel.playNextInQueue(it.id) },
                                    onAddToQueue = { viewModel.addToQueue(it.id) },
                                    onScan = ::triggerScan,
                                    onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                    listState = songsListState
                                )
                            }

                            LibraryTab.PLAYLISTS -> {
                                val activePl = selectedPlaylistId?.let { id ->
                                    playlistUiModels.find { it.playlist.playlistId == id }
                                }
                                when {
                                    showingFavorites -> {
                                        DrillDownTrackList(
                                            headerTitle = "Favorites",
                                            tracks = favoriteTracks,
                                            currentTrackId = miniPlayer.currentTrack?.id,
                                            favoriteIds = favoriteIds,
                                            onBack = { showingFavorites = false },
                                            onPlayTrack = { t ->
                                                viewModel.playTrack(t, favoriteTracks)
                                                onOpenPlayer()
                                            },
                                            onAddToPlaylist = { playlistTargetTrack = it },
                                            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                            onShareTrack = ::shareTrack,
                                            onShowDetails = { viewModel.openTrackDetails(it) },
                                            onHideTrack = { viewModel.hideTrack(it) },
                                            onDeleteTrack = { deleteConfirmTrack = it },
                                            onPlayNext = { viewModel.playNextInQueue(it.id) },
                                            onAddToQueue = { viewModel.addToQueue(it.id) }
                                        )
                                    }
                                    activePl != null -> {
                                        DrillDownTrackList(
                                            headerTitle = activePl.playlist.name,
                                            tracks = activePl.tracks,
                                            currentTrackId = miniPlayer.currentTrack?.id,
                                            favoriteIds = favoriteIds,
                                            onBack = { selectedPlaylistId = null },
                                            onPlayTrack = { t ->
                                                viewModel.playTrack(t, activePl.tracks)
                                                onOpenPlayer()
                                            },
                                            onAddToPlaylist = { playlistTargetTrack = it },
                                            onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                            onShareTrack = ::shareTrack,
                                            onShowDetails = { viewModel.openTrackDetails(it) },
                                            onHideTrack = { viewModel.hideTrack(it) },
                                            onDeleteTrack = { deleteConfirmTrack = it },
                                            onPlayNext = { viewModel.playNextInQueue(it.id) },
                                            onAddToQueue = { viewModel.addToQueue(it.id) },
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
                                val group = selectedAlbumGroup
                                if (group == null) {
                                    GroupListBody(
                                        groups = albumGroups,
                                        isAlbum = true,
                                        emptyMessage = "No albums available yet.",
                                        onSelectGroup = { selectedAlbumGroup = it },
                                        onScan = ::triggerScan,
                                        onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                        listState = albumsListState
                                    )
                                } else {
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = miniPlayer.currentTrack?.id,
                                        favoriteIds = favoriteIds,
                                        onBack = { selectedAlbumGroup = null },
                                        onPlayTrack = { t ->
                                            viewModel.playTrack(t, group.tracks)
                                            onOpenPlayer()
                                        },
                                        onAddToPlaylist = { playlistTargetTrack = it },
                                        onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                        onShareTrack = ::shareTrack,
                                        onShowDetails = { viewModel.openTrackDetails(it) },
                                        onHideTrack = { viewModel.hideTrack(it) },
                                        onDeleteTrack = { deleteConfirmTrack = it },
                                        onPlayNext = { viewModel.playNextInQueue(it.id) },
                                        onAddToQueue = { viewModel.addToQueue(it.id) }
                                    )
                                }
                            }

                            LibraryTab.ARTISTS -> {
                                val group = selectedArtistGroup
                                if (group == null) {
                                    GroupListBody(
                                        groups = artistGroups,
                                        isAlbum = false,
                                        emptyMessage = "No artists available yet.",
                                        onSelectGroup = { selectedArtistGroup = it },
                                        onScan = ::triggerScan,
                                        onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                        listState = artistsListState
                                    )
                                } else {
                                    DrillDownTrackList(
                                        headerTitle = group.name,
                                        tracks = group.tracks,
                                        currentTrackId = miniPlayer.currentTrack?.id,
                                        favoriteIds = favoriteIds,
                                        onBack = { selectedArtistGroup = null },
                                        onPlayTrack = { t ->
                                            viewModel.playTrack(t, group.tracks)
                                            onOpenPlayer()
                                        },
                                        onAddToPlaylist = { playlistTargetTrack = it },
                                        onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                        onShareTrack = ::shareTrack,
                                        onShowDetails = { viewModel.openTrackDetails(it) },
                                        onHideTrack = { viewModel.hideTrack(it) },
                                        onDeleteTrack = { deleteConfirmTrack = it },
                                        onPlayNext = { viewModel.playNextInQueue(it.id) },
                                        onAddToQueue = { viewModel.addToQueue(it.id) }
                                    )
                                }
                            }

                            LibraryTab.OTHER_AUDIO -> {
                                TrackListBody(
                                    tracks = otherAudioTracks,
                                    currentTrackId = miniPlayer.currentTrack?.id,
                                    favoriteIds = favoriteIds,
                                    emptyTitle = if (searchQuery.isNotBlank()) "No matching audio" else "No other audio files",
                                    emptySubtitle = "Recordings, voice clips, and other audio appear here.",
                                    onPlayTrack = { t ->
                                        viewModel.playTrack(t, otherAudioTracks)
                                        onOpenPlayer()
                                    },
                                    onAddToPlaylist = { playlistTargetTrack = it },
                                    onToggleFavorite = { viewModel.toggleFavorite(it.id) },
                                    onShareTrack = ::shareTrack,
                                    onShowDetails = { viewModel.openTrackDetails(it) },
                                    onHideTrack = { viewModel.hideTrack(it) },
                                    onDeleteTrack = { deleteConfirmTrack = it },
                                    onPlayNext = { viewModel.playNextInQueue(it.id) },
                                    onAddToQueue = { viewModel.addToQueue(it.id) },
                                    onScan = ::triggerScan,
                                    onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                    listState = otherAudioListState
                                )
                            }
                        }
                    }
                }
            }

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
                    onDragOpenEnd = onDragPlayerOpenEnd
                )
            } else {
                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }

        // Dedicated left-edge swipe hot-zone (24dp) when drawer is closed: opens 1:1 with finger without blocking vertical lists or pager
        if (drawerProgress.value < 0.05f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(top = 64.dp, bottom = 72.dp)
                    .fillMaxHeight()
                    .width(24.dp)
                    .pointerInput(drawerWidthPx) {
                        val velocityTracker = VelocityTracker()
                        var accumX = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                accumX = 0f
                                velocityTracker.resetTracking()
                            },
                            onDragEnd = {
                                val velX = velocityTracker.calculateVelocity().x
                                if (drawerProgress.value > 0.25f || velX > 520f) {
                                    openDrawerSmoothly(velX)
                                } else {
                                    closeDrawerSmoothly(velX)
                                }
                                accumX = 0f
                            },
                            onDragCancel = {
                                closeDrawerSmoothly(0f)
                                accumX = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (dragAmount > 0f || accumX > 0f) {
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    accumX += dragAmount
                                    val frac = (accumX / drawerWidthPx.coerceAtLeast(300f)).coerceIn(0f, 1f)
                                    scope.launch { drawerProgress.snapTo(frac) }
                                }
                            }
                        )
                    }
                    .testTag("drawer_left_edge_swipe_zone")
            )
        }

        // Left-Side Full-Height Navigation Drawer overlay with continuous interactive progress
        HalfScreenNavigationOverlay(
            progress = drawerProgress.value,
            selectedSection = drawerSection,
            miniPlayer = miniPlayer,
            onDismiss = { closeDrawerSmoothly() },
            onDragDelta = { dx ->
                val cur = drawerProgress.value
                val next = (cur + dx / drawerWidthPx.coerceAtLeast(300f)).coerceIn(0f, 1f)
                scope.launch { drawerProgress.snapTo(next) }
            },
            onDragEnd = { velX ->
                if (velX < -520f || drawerProgress.value < 0.62f) {
                    closeDrawerSmoothly(velX)
                } else {
                    openDrawerSmoothly(velX)
                }
            },
            onDrawerWidthMeasured = { measuredW ->
                drawerWidthPx = measuredW
            },
            onSelectSection = { sec ->
                selectedFolderPath = null
                selectedPlaylistId = null
                showingFavorites = false
                viewModel.selectDrawerSection(sec)
            },
            onOpenRecorder = { showRecorderSheet = true },
            onOpenAudioPicker = { audioPickerLauncher.launch(arrayOf("audio/*")) },
            onScanDevice = ::triggerScan,
            onAddFolder = { folderPickerLauncher.launch(null) },
            onOpenSettings = onOpenSettings,
            onOpenPlayer = onOpenPlayer,
            onTogglePlay = viewModel.coordinator::togglePlayPause
        )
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
        AddToPlaylistSheet(
            track = target,
            isFavorite = target.id in favoriteIds,
            playlists = playlistUiModels,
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
