package com.example.findart_mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class MainTab(val label: String, val icon: ImageVector) {
    DISCOVER("Odkrywaj", Icons.Default.Explore),
    MAP("Mapa", Icons.Default.Map),
    FAVORITES("Moja lista", Icons.Default.Bookmark),
    ACCOUNT("Konto", Icons.Default.Person)
}

enum class TimeFilter(val label: String) {
    ALL("Wszystkie"),
    CURRENT("Aktualne"),
    LAST_CHANCE("Ostatnia szansa"),
    WEEKEND("Ten weekend"),
    CUSTOM_DATE("Wybierz datę"),
    PAST("Archiwum")
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            FindArtTheme {
                FindArtApp()
            }
        }
    }

    @Composable
    fun FindArtApp() {
        val context = LocalContext.current
        val authManager = remember { AuthManager(context) }
        val favoritesManager = remember { FavoritesManager(context) }
        val interactionsManager = remember { InteractionsManager(context) }

        var currentUser by remember { mutableStateOf<UserProfile?>(authManager.getCurrentUser()) }
        var favoriteIds by remember(currentUser?.email) {
            mutableStateOf(favoritesManager.getFavorites(currentUser?.email))
        }
        var visitedIds by remember(currentUser?.email) {
            mutableStateOf(interactionsManager.getVisited(currentUser?.email))
        }

        val handleToggleWantToVisit: (Int) -> Unit = { id ->
            val wasFavorite = id in favoriteIds
            favoriteIds = favoritesManager.toggleFavorite(id, currentUser?.email)
            // Jeśli dodajemy do "Chcę pójść", zdejmujemy z "Odwiedzone"
            if (!wasFavorite && id in visitedIds) {
                visitedIds = interactionsManager.toggleVisited(id, currentUser?.email)
            }
        }

        val handleToggleVisited: (Int) -> Unit = { id ->
            val wasVisited = id in visitedIds
            visitedIds = interactionsManager.toggleVisited(id, currentUser?.email)
            // Jeśli oznaczamy jako "Odwiedzone", przenosimy z listy "Chcę pójść"
            if (!wasVisited && id in favoriteIds) {
                favoriteIds = favoritesManager.toggleFavorite(id, currentUser?.email)
            }
        }

        var exhibitions by remember { mutableStateOf<List<Exhibition>>(emptyList()) }
        var currentExhibitions by remember { mutableStateOf<List<Exhibition>>(emptyList()) }
        var eventTypes by remember { mutableStateOf<List<String>>(emptyList()) }
        var galleries by remember { mutableStateOf<List<Gallery>>(emptyList()) }
        var galleryMap: Map<Int, List<String>> by remember { mutableStateOf(emptyMap()) }

        var loading by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }

        var selectedTab by remember { mutableStateOf(MainTab.DISCOVER) }
        var selectedExhibitionId by remember { mutableStateOf<Int?>(null) }

        var search by remember { mutableStateOf("") }
        var timeFilter by remember { mutableStateOf(TimeFilter.CURRENT) }
        var pickedDateYmd by remember { mutableStateOf<Int?>(null) }
        var selectedType by remember { mutableStateOf("Wszystkie typy") }
        var selectedGallery by remember { mutableStateOf("Wszystkie galerie") }
        var sortOrder by remember { mutableStateOf("Data") }

        BackHandler(enabled = selectedExhibitionId != null) {
            selectedExhibitionId = null
        }

        LaunchedEffect(Unit) {
            try {
                // 1) Najpierw pobierz/zweryfikuj bazę z serwera (przed DatabaseManager,
                //    bo on otwiera plik z filesDir i rzuci wyjątkiem, jeśli go nie ma).
                val updateResult = withContext(Dispatchers.IO) {
                    runCatching {
                        DatabaseDownloader(applicationContext).updateDatabase()
                    }
                }
                updateResult.onSuccess {
                    android.util.Log.i("FindArt", "Baza: $it")
                }.onFailure {
                    android.util.Log.w("FindArt", "Nie udało się zaktualizować bazy", it)
                }

                // 2) Teraz czytamy dane z (potencjalnie świeżej) bazy.
                val manager = DatabaseManager(applicationContext)
                val result = withContext(Dispatchers.IO) {
                    Triple(
                        manager.getExhibitions(),
                        manager.getEventTypes(),
                        Pair(
                            manager.getGalleries(),
                            manager.getExhibitionGalleryNames()
                        )
                    ) to manager.getCurrentExhibitions()
                }
                exhibitions = result.first.first
                eventTypes = result.first.second
                galleries = result.first.third.first
                galleryMap = result.first.third.second
                currentExhibitions = result.second
            } catch (e: Exception) {
                error = e.message ?: "Nie udało się odczytać bazy."
            } finally {
                loading = false
            }
        }

        val currentIds = remember(currentExhibitions) {
            currentExhibitions.map { it.id }.toSet()
        }

        val filteredExhibitions = remember(
            exhibitions, currentIds, search, timeFilter, pickedDateYmd,
            selectedType, selectedGallery, sortOrder, galleryMap, currentUser
        ) {
            val (satYmd, sunYmd) = DateHelper.upcomingWeekendYmd()
            val preferred = currentUser?.preferredTypes.orEmpty()

            exhibitions
                .filter { ex ->
                    val matchesSearch = search.isBlank() ||
                            ex.title.contains(search, ignoreCase = true) ||
                            (galleryMap[ex.id]?.any { it.contains(search, ignoreCase = true) } == true)

                    val matchesType = selectedType == "Wszystkie typy" ||
                            ex.eventType == selectedType

                    val matchesGallery = selectedGallery == "Wszystkie galerie" ||
                            galleryMap[ex.id]?.contains(selectedGallery) == true

                    val status = DateHelper.getStatus(ex, currentIds)
                    val left = DateHelper.daysRemaining(ex)
                    val matchesTime = when (timeFilter) {
                        TimeFilter.ALL -> true
                        TimeFilter.CURRENT -> status == ExhibitionStatus.CURRENT
                        TimeFilter.LAST_CHANCE -> status == ExhibitionStatus.CURRENT &&
                                left != null && left in 0..7
                        TimeFilter.WEEKEND -> DateHelper.isActiveOn(ex, satYmd) ||
                                DateHelper.isActiveOn(ex, sunYmd)
                        TimeFilter.CUSTOM_DATE -> pickedDateYmd?.let {
                            DateHelper.isActiveOn(ex, it)
                        } ?: true
                        TimeFilter.PAST -> status == ExhibitionStatus.PAST
                    }

                    matchesSearch && matchesType && matchesGallery && matchesTime
                }
                .let { list ->
                    when (sortOrder) {
                        "Alfabetycznie" -> list.sortedBy { it.title.lowercase() }
                        "Dla Ciebie" -> list.sortedByDescending {
                            if (it.eventType != null && it.eventType in preferred) 1 else 0
                        }
                        "Kończące się" -> list.sortedBy {
                            DateHelper.daysRemaining(it) ?: Int.MAX_VALUE
                        }
                        else -> list.sortedBy { it.startDate ?: "9999" }
                    }
                }
        }
        val activeId = selectedExhibitionId
        if (activeId != null) {
            ExhibitionDetailScreen(
                exhibitionId = activeId,
                allExhibitions = exhibitions,
                galleryMap = galleryMap,
                currentIds = currentIds,
                currentUser = currentUser,
                isFavorite = activeId in favoriteIds,
                isVisited = activeId in visitedIds,
                interactionsManager = interactionsManager,
                onToggleFavorite = { handleToggleWantToVisit(activeId) },
                onToggleVisited = { handleToggleVisited(activeId) },
                onSelectExhibition = { selectedExhibitionId = it },
                onBack = { selectedExhibitionId = null }
            )
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                icon = {
                                    val badgeCount = (favoriteIds + visitedIds).size
                                    if (tab == MainTab.FAVORITES && badgeCount > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text("$badgeCount") } }
                                        ) {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (selectedTab) {
                        MainTab.DISCOVER -> DiscoverScreen(
                            exhibitions = filteredExhibitions,
                            allCurrentCount = exhibitions.count {
                                DateHelper.getStatus(it, currentIds) == ExhibitionStatus.CURRENT
                            },
                            currentIds = currentIds,
                            galleryMap = galleryMap,
                            eventTypes = eventTypes,
                            galleries = galleries,
                            favoriteIds = favoriteIds,
                            visitedIds = visitedIds,
                            allVisitedExhibitions = exhibitions.filter { it.id in visitedIds },
                            preferredTypes = currentUser?.preferredTypes.orEmpty(),
                            userName = currentUser?.name,
                            interactionsManager = interactionsManager,
                            search = search,
                            timeFilter = timeFilter,
                            pickedDateYmd = pickedDateYmd,
                            selectedType = selectedType,
                            selectedGallery = selectedGallery,
                            sortOrder = sortOrder,
                            loading = loading,
                            error = error,
                            onSearchChange = { search = it },
                            onTimeFilterChange = { timeFilter = it },
                            onPickedDateChange = { pickedDateYmd = it },
                            onTypeChange = { selectedType = it },
                            onGalleryChange = { selectedGallery = it },
                            onSortChange = { sortOrder = it },
                            onClearFilters = {
                                search = ""
                                timeFilter = TimeFilter.ALL
                                pickedDateYmd = null
                                selectedType = "Wszystkie typy"
                                selectedGallery = "Wszystkie galerie"
                                sortOrder = "Data"
                            },
                            onToggleFavorite = handleToggleWantToVisit,
                            onExhibitionClick = { selectedExhibitionId = it },
                            onSurpriseMe = {
                                val pool = filteredExhibitions.ifEmpty { exhibitions }
                                pool.randomOrNull()?.let { selectedExhibitionId = it.id }
                            }
                        )

                        MainTab.MAP -> GalleryMapScreen(
                            galleries = galleries,
                            exhibitions = exhibitions,
                            currentIds = currentIds,
                            galleryMap = galleryMap,
                            onExhibitionClick = { selectedExhibitionId = it }
                        )

                        MainTab.FAVORITES -> MyListScreen(
                            favoriteExhibitions = exhibitions.filter { it.id in favoriteIds },
                            visitedExhibitions = exhibitions.filter { it.id in visitedIds },
                            currentIds = currentIds,
                            galleryMap = galleryMap,
                            favoriteIds = favoriteIds,
                            visitedIds = visitedIds,
                            preferredTypes = currentUser?.preferredTypes.orEmpty(),
                            interactionsManager = interactionsManager,
                            onToggleFavorite = handleToggleWantToVisit,
                            onExhibitionClick = { selectedExhibitionId = it }
                        )

                        MainTab.ACCOUNT -> AccountScreen(
                            currentUser = currentUser,
                            eventTypes = eventTypes,
                            favoritesCount = favoriteIds.size,
                            visitedCount = visitedIds.size,
                            onLogin = { email, pass ->
                                val res = authManager.login(email, pass)
                                res.onSuccess { currentUser = it }
                                res.exceptionOrNull()?.message
                            },
                            onRegister = { name, email, pass ->
                                val res = authManager.register(name, email, pass)
                                res.onSuccess { currentUser = it }
                                res.exceptionOrNull()?.message
                            },
                            onUpdatePreferredTypes = { types ->
                                currentUser = authManager.updatePreferredTypes(types)
                            },
                            onLogout = {
                                authManager.logout()
                                currentUser = null
                            }
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun DiscoverScreen(
        exhibitions: List<Exhibition>,
        allCurrentCount: Int,
        currentIds: Set<Int>,
        galleryMap: Map<Int, List<String>>,
        eventTypes: List<String>,
        galleries: List<Gallery>,
        favoriteIds: Set<Int>,
        visitedIds: Set<Int>,
        allVisitedExhibitions: List<Exhibition>,
        preferredTypes: Set<String>,
        userName: String?,
        interactionsManager: InteractionsManager,
        search: String,
        timeFilter: TimeFilter,
        pickedDateYmd: Int?,
        selectedType: String,
        selectedGallery: String,
        sortOrder: String,
        loading: Boolean,
        error: String?,
        onSearchChange: (String) -> Unit,
        onTimeFilterChange: (TimeFilter) -> Unit,
        onPickedDateChange: (Int?) -> Unit,
        onTypeChange: (String) -> Unit,
        onGalleryChange: (String) -> Unit,
        onSortChange: (String) -> Unit,
        onClearFilters: () -> Unit,
        onToggleFavorite: (Int) -> Unit,
        onExhibitionClick: (Int) -> Unit,
        onSurpriseMe: () -> Unit
    ) {
        var showFilterSheet by remember { mutableStateOf(false) }
        var showDatePicker by remember { mutableStateOf(false) }

        val activeExtraFilters = listOf(
            selectedType != "Wszystkie typy",
            selectedGallery != "Wszystkie galerie",
            sortOrder != "Data"
        ).count { it }

        Column(modifier = Modifier.fillMaxSize()) {
            val recommendedForYou = remember(
                allVisitedExhibitions, exhibitions, galleryMap, currentIds
            ) {
                if (allVisitedExhibitions.isEmpty()) emptyList()
                else RecommendationEngine.getRecommendationsForVisited(
                    visitedExhibitions = allVisitedExhibitions,
                    allExhibitions = exhibitions,
                    galleryMap = galleryMap,
                    onlyIds = currentIds,   // pokazujemy tylko aktualne w „Polecane"
                    limit = 8
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (userName != null) "Cześć, $userName" else "FindArt",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Wrocław • $allCurrentCount aktualnych wystaw",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalIconButton(onClick = onSurpriseMe) {
                    Icon(Icons.Default.Casino, contentDescription = "Wylosuj wystawę")
                }

                Spacer(Modifier.width(6.dp))

                BadgedBox(
                    badge = {
                        if (activeExtraFilters > 0) {
                            Badge { Text("$activeExtraFilters") }
                        }
                    }
                ) {
                    FilledTonalIconButton(onClick = { showFilterSheet = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Filtry")
                    }
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = { Text("Szukaj wystawy lub galerii...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Wyczyść")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimeFilter.entries.forEach { tf ->
                    val label = if (tf == TimeFilter.CUSTOM_DATE && pickedDateYmd != null) {
                        DateHelper.ymdToDisplay(pickedDateYmd)
                    } else {
                        tf.label
                    }
                    FilterChip(
                        selected = timeFilter == tf,
                        onClick = {
                            if (tf == TimeFilter.CUSTOM_DATE) {
                                showDatePicker = true
                            } else {
                                onTimeFilterChange(tf)
                            }
                        },
                        leadingIcon = if (tf == TimeFilter.CUSTOM_DATE) {
                            { Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Błąd: $error", color = MaterialTheme.colorScheme.error)
                }
                exhibitions.isEmpty() -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Palette,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Brak wystaw dla wybranych filtrów",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onClearFilters) {
                            Text("Pokaż wszystkie wystawy")
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (recommendedForYou.isNotEmpty()) {
                            item {
                                Text(
                                    "Polecane dla Ciebie",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                            item {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(recommendedForYou, key = { "rec_${it.exhibition.id}" }) { rec ->
                                        Card(
                                            modifier = Modifier
                                                .width(200.dp)
                                                .clickable { onExhibitionClick(rec.exhibition.id) },
                                            shape = RoundedCornerShape(16.dp)
                                        ) {
                                            Column {
                                                if (!rec.exhibition.imageUrl.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = rec.exhibition.imageUrl,
                                                        contentDescription = rec.exhibition.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(100.dp)
                                                    )
                                                }
                                                Column(Modifier.padding(10.dp)) {
                                                    Text(
                                                        rec.exhibition.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        "${rec.matchPercent}% trafności",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Text(
                                text = "Znaleziono: ${exhibitions.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        items(exhibitions, key = { it.id }) { exhibition ->
                            ExhibitionCard(
                                exhibition = exhibition,
                                status = DateHelper.getStatus(exhibition, currentIds),
                                galleryNames = galleryMap[exhibition.id].orEmpty(),
                                isFavorite = exhibition.id in favoriteIds,
                                isVisited = exhibition.id in visitedIds,
                                isRecommended = exhibition.eventType != null &&
                                        exhibition.eventType in preferredTypes,
                                ratingSummary = interactionsManager.getRatingSummary(exhibition.id),
                                onToggleFavorite = { onToggleFavorite(exhibition.id) },
                                onClick = { onExhibitionClick(exhibition.id) }
                            )
                        }
                    }
                }
            }
        }

        if (showDatePicker) {
            val datePickerState = rememberDatePickerState()
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(
                        onClick = {
                            datePickerState.selectedDateMillis?.let { millis ->
                                onPickedDateChange(DateHelper.utcMillisToYmd(millis))
                                onTimeFilterChange(TimeFilter.CUSTOM_DATE)
                            }
                            showDatePicker = false
                        }
                    ) { Text("Pokaż wystawy") }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) { Text("Anuluj") }
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }

        if (showFilterSheet) {
            ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Filtry i sortowanie",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    FilterDropdown(
                        label = "Typ wydarzenia",
                        selected = selectedType,
                        options = listOf("Wszystkie typy") + eventTypes,
                        onSelected = onTypeChange
                    )

                    FilterDropdown(
                        label = "Galeria",
                        selected = selectedGallery,
                        options = listOf("Wszystkie galerie") + galleries.map { it.name },
                        onSelected = onGalleryChange
                    )

                    FilterDropdown(
                        label = "Sortowanie",
                        selected = sortOrder,
                        options = listOf("Data", "Kończące się", "Alfabetycznie", "Dla Ciebie"),
                        onSelected = onSortChange
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onClearFilters()
                                showFilterSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Wyczyść") }

                        Button(
                            onClick = { showFilterSheet = false },
                            modifier = Modifier.weight(1f)
                        ) { Text("Zastosuj") }
                    }
                }
            }
        }
    }

    @Composable
    fun MyListScreen(
        favoriteExhibitions: List<Exhibition>,
        visitedExhibitions: List<Exhibition>,
        currentIds: Set<Int>,
        galleryMap: Map<Int, List<String>>,
        favoriteIds: Set<Int>,
        visitedIds: Set<Int>,
        preferredTypes: Set<String>,
        interactionsManager: InteractionsManager,
        onToggleFavorite: (Int) -> Unit,
        onExhibitionClick: (Int) -> Unit
    ) {
        var subTab by remember { mutableIntStateOf(0) }
        val displayedList = if (subTab == 0) favoriteExhibitions else visitedExhibitions

        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Moja lista",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            )

            TabRow(selectedTabIndex = subTab) {
                Tab(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    text = { Text("Chcę pójść (${favoriteExhibitions.size})") }
                )
                Tab(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    text = { Text("Odwiedzone (${visitedExhibitions.size})") }
                )
            }

            if (displayedList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            if (subTab == 0) Icons.Outlined.FavoriteBorder else Icons.Default.CheckCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (subTab == 0) "Brak zapisanych wystaw" else "Brak odwiedzonych wystaw",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (subTab == 0) {
                                "Kliknij serduszko lub przycisk „Chcę pójść”, żeby zaplanować wizytę."
                            } else {
                                "Oznacz wystawę jako odwiedzoną na ekranie jej szczegółów."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(displayedList, key = { it.id }) { ex ->
                        ExhibitionCard(
                            exhibition = ex,
                            status = DateHelper.getStatus(ex, currentIds),
                            galleryNames = galleryMap[ex.id].orEmpty(),
                            isFavorite = ex.id in favoriteIds,
                            isVisited = ex.id in visitedIds,
                            isRecommended = ex.eventType != null && ex.eventType in preferredTypes,
                            ratingSummary = interactionsManager.getRatingSummary(ex.id),
                            onToggleFavorite = { onToggleFavorite(ex.id) },
                            onClick = { onExhibitionClick(ex.id) }
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun ExhibitionCard(
        exhibition: Exhibition,
        status: ExhibitionStatus,
        galleryNames: List<String>,
        isFavorite: Boolean,
        isVisited: Boolean,
        isRecommended: Boolean,
        ratingSummary: Pair<Double, Int>?,
        onToggleFavorite: () -> Unit,
        onClick: () -> Unit
    ) {
        val countdown = remember(exhibition, status) {
            DateHelper.countdownBadge(exhibition, status)
        }
        val eventHours = remember(exhibition) {
            DateHelper.extractEventHours(exhibition)
        }
        val isVernissage = remember(exhibition) {
            DateHelper.isVernissage(exhibition)
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (!exhibition.imageUrl.isNullOrBlank()) 190.dp else 86.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (!exhibition.imageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = exhibition.imageUrl,
                            contentDescription = exhibition.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.28f),
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.55f)
                                        )
                                    )
                                )
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .padding(end = 44.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusBadge(status)

                        countdown?.let { (text, isUrgent) ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isUrgent) Color(0xFFD84315) else Color(0xCC1E1C19)
                            ) {
                                Text(
                                    text = text,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if (isRecommended) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "Dla Ciebie",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(38.dp)
                    ) {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Chcę pójść",
                                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (eventHours != null || isVernissage) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xDD141311)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = Color(0xFFFFB59D),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    val label = buildString {
                                        if (isVernissage) append("Wernisaż")
                                        if (eventHours != null) {
                                            if (isNotEmpty()) append(" • ")
                                            append("godz. $eventHours")
                                        }
                                    }
                                    Text(
                                        text = label,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        if (isVisited) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xDD1E7E34)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Odwiedzone",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        exhibition.eventType?.takeIf { it.isNotBlank() }?.let { type ->
                            Text(
                                text = type.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        } ?: Spacer(Modifier.weight(1f))

                        ratingSummary?.let { (avg, count) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "%.1f (%d)".format(avg, count),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Text(
                        text = exhibition.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (galleryNames.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Place,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = galleryNames.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val startStr = formatDate(exhibition.startDate)
                    val endStr = formatDate(exhibition.endDate)
                    val dateLabel = when {
                        startStr != null && endStr != null && startStr == endStr -> startStr
                        startStr != null && endStr != null -> "$startStr – $endStr"
                        startStr != null && DateHelper.isSingleDayEvent(exhibition) -> startStr
                        startStr != null -> "Od $startStr"
                        endStr != null -> "Do $endStr"
                        else -> null
                    }
                    dateLabel?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun StatusBadge(status: ExhibitionStatus) {
        val (bg, fg) = when (status) {
            ExhibitionStatus.CURRENT -> Color(0xFF1E7E34) to Color.White
            ExhibitionStatus.UPCOMING -> Color(0xFF1565C0) to Color.White
            ExhibitionStatus.PAST -> Color(0xFF5F5B56) to Color.White
            ExhibitionStatus.UNKNOWN -> Color(0xFF7A756F) to Color.White
        }
        Surface(shape = RoundedCornerShape(50), color = bg) {
            Text(
                text = status.label,
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }

    @Composable
    fun FilterDropdown(
        label: String,
        selected: String,
        options: List<String>,
        onSelected: (String) -> Unit
    ) {
        var expanded by remember { mutableStateOf(false) }

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "$label: $selected",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }

    @Composable
    fun ExhibitionDetailScreen(
        exhibitionId: Int,
        allExhibitions: List<Exhibition>,
        galleryMap: Map<Int, List<String>>,
        currentIds: Set<Int>,
        currentUser: UserProfile?,
        isFavorite: Boolean,
        isVisited: Boolean,
        interactionsManager: InteractionsManager,
        onToggleFavorite: () -> Unit,
        onToggleVisited: () -> Unit,
        onSelectExhibition: (Int) -> Unit,
        onBack: () -> Unit
    ) {
        var details by remember(exhibitionId) { mutableStateOf<ExhibitionDetails?>(null) }
        var loading by remember(exhibitionId) { mutableStateOf(true) }
        var error by remember(exhibitionId) { mutableStateOf<String?>(null) }
        val context = LocalContext.current

        var comments by remember(exhibitionId) {
            mutableStateOf(interactionsManager.getComments(exhibitionId))
        }
        var newRating by remember(exhibitionId) { mutableIntStateOf(5) }
        var newCommentText by remember(exhibitionId) { mutableStateOf("") }
        var showInviteDialog by remember { mutableStateOf(false) }

        LaunchedEffect(exhibitionId) {
            loading = true
            error = null
            try {
                details = withContext(Dispatchers.IO) {
                    DatabaseManager(applicationContext).getExhibitionDetails(exhibitionId)
                }
            } catch (e: Exception) {
                error = e.message ?: "Nie udało się pobrać szczegółów."
            } finally {
                loading = false
            }
        }

        Scaffold { padding ->
            when {
                loading -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }

                error != null -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć")
                    }
                    Text("Błąd: $error", color = MaterialTheme.colorScheme.error)
                }

                details != null -> {
                    val exhibition = details!!.exhibition
                    val firstGallery = details!!.galleries.firstOrNull()
                    val status = DateHelper.getStatus(exhibition, currentIds)
                    val countdown = DateHelper.countdownBadge(exhibition, status)
                    val eventHours = DateHelper.extractEventHours(exhibition)
                    val isVernissage = DateHelper.isVernissage(exhibition)

                    var showOnlyCurrentSimilar by remember(exhibitionId) { mutableStateOf(false) }
                    var showAllSimilar by remember(exhibitionId) { mutableStateOf(false) }

                    val similarExhibitions = remember(
                        exhibition, allExhibitions, galleryMap, currentIds, showOnlyCurrentSimilar
                    ) {
                        val result = RecommendationEngine.getSimilarExhibitions(
                            target = exhibition,
                            allExhibitions = allExhibitions,
                            galleryMap = galleryMap,
                            onlyIds = if (showOnlyCurrentSimilar) currentIds else null,
                            limit = 10
                        )
                        android.util.Log.d(
                            "FindArt",
                            "Similar mode=${if (showOnlyCurrentSimilar) "Aktualne" else "Wszystkie"}, " +
                                    "currentIds.size=${currentIds.size}, results=${result.size}"
                        )
                        result.forEach { rec ->
                            android.util.Log.d(
                                "FindArt",
                                "  id=${rec.exhibition.id}, inCurrentIds=${rec.exhibition.id in currentIds}, " +
                                        "start=${rec.exhibition.startDate}, end=${rec.exhibition.endDate}, " +
                                        "${rec.matchPercent}% – ${rec.exhibition.title}"
                            )
                        }
                        result
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentPadding = PaddingValues(bottom = 36.dp)
                    ) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (!exhibition.imageUrl.isNullOrBlank()) 290.dp else 110.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (!exhibition.imageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = exhibition.imageUrl,
                                        contentDescription = exhibition.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.Black.copy(alpha = 0.25f),
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.6f)
                                                    )
                                                )
                                            )
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(16.dp)
                                ) {
                                    IconButton(onClick = onBack) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Wróć"
                                        )
                                    }
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(16.dp)
                                ) {
                                    IconButton(onClick = onToggleFavorite) {
                                        Icon(
                                            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = "Chcę pójść",
                                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }

                                if (eventHours != null || isVernissage) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color(0xE0141311),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(16.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Schedule,
                                                contentDescription = null,
                                                tint = Color(0xFFFFB59D),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            val overlayText = buildString {
                                                if (isVernissage) append("Wernisaż")
                                                if (eventHours != null) {
                                                    if (isNotEmpty()) append(" • ")
                                                    append("godz. $eventHours")
                                                }
                                            }
                                            Text(
                                                text = overlayText,
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusBadge(status)

                                    countdown?.let { (text, isUrgent) ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (isUrgent) Color(0xFFD84315) else MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = text,
                                                color = if (isUrgent) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    exhibition.eventType?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                Text(
                                    text = exhibition.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val startFormatted = formatDate(exhibition.startDate)
                                        val endFormatted = formatDate(exhibition.endDate)
                                        if (startFormatted != null) {
                                            val label = if (endFormatted == null && DateHelper.isSingleDayEvent(exhibition)) {
                                                "Data wydarzenia: $startFormatted"
                                            } else {
                                                "Rozpoczęcie: $startFormatted"
                                            }
                                            Text(label, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        if (endFormatted != null) {
                                            Text("Zakończenie: $endFormatted", style = MaterialTheme.typography.bodyMedium)
                                        }
                                        eventHours?.let {
                                            Text("Godziny: $it", style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }

                                // Rząd 1: Wyraźny wybór między "Chcę pójść" a "Odwiedzone"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isFavorite) {
                                        Button(
                                            onClick = onToggleFavorite,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Icon(Icons.Default.Favorite, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Chcę pójść")
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = onToggleFavorite,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Icon(Icons.Outlined.FavoriteBorder, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Chcę pójść")
                                        }
                                    }

                                    if (isVisited) {
                                        Button(
                                            onClick = onToggleVisited,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF1E7E34)
                                            )
                                        ) {
                                            Icon(Icons.Default.CheckCircle, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Odwiedzone")
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = onToggleVisited,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Icon(Icons.Default.CheckCircleOutline, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Odwiedzone")
                                        }
                                    }
                                }

                                // Rząd 2: Zaproś + Kalendarz + Prowadź
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { showInviteDialog = true },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                    ) {
                                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Zaproś", maxLines = 1)
                                    }

                                    FilledTonalButton(
                                        onClick = {
                                            val startYmd = DateHelper.parseToYmd(exhibition.startDate)
                                                ?: DateHelper.todayYmd()
                                            val endYmd = DateHelper.effectiveEndYmd(exhibition)
                                                ?: startYmd
                                            val calIntent = Intent(Intent.ACTION_INSERT).apply {
                                                data = CalendarContract.Events.CONTENT_URI
                                                putExtra(CalendarContract.Events.TITLE, exhibition.title)
                                                putExtra(
                                                    CalendarContract.Events.EVENT_LOCATION,
                                                    listOfNotNull(firstGallery?.name, firstGallery?.address)
                                                        .joinToString(", ")
                                                )
                                                putExtra(
                                                    CalendarContract.EXTRA_EVENT_BEGIN_TIME,
                                                    DateHelper.ymdToMillis(startYmd)
                                                )
                                                putExtra(
                                                    CalendarContract.EXTRA_EVENT_END_TIME,
                                                    DateHelper.ymdToMillis(endYmd)
                                                )
                                                putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                                            }
                                            context.startActivity(calIntent)
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                    ) {
                                        Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Kalendarz", maxLines = 1)
                                    }

                                    if (firstGallery != null) {
                                        FilledTonalButton(
                                            onClick = {
                                                val query = listOfNotNull(
                                                    firstGallery.name,
                                                    firstGallery.address,
                                                    firstGallery.city ?: "Wrocław"
                                                ).joinToString(", ")
                                                val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
                                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                        ) {
                                            Icon(Icons.Default.Directions, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Prowadź", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        // Opis
                        item {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "O wystawie",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = exhibition.description
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "Brak opisu.",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }

                        // Galerie
                        item {
                            Text(
                                text = "Lokalizacja",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)
                            )
                        }

                        items(details!!.galleries) { gallery ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Place,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            gallery.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        gallery.address?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall)
                                        }
                                        gallery.city?.let {
                                            Text(
                                                it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Oryginalne źródło
                        item {
                            exhibition.sourceUrl
                                ?.takeIf { it.isNotBlank() }
                                ?.let { source ->
                                    OutlinedButton(
                                        onClick = {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(source))
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 14.dp)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Default.OpenInBrowser, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Otwórz oryginalne źródło")
                                    }
                                }
                        }

                        // PODOBNE WYSTAWY (TF-IDF)
                        // Nagłówek + toggle
                        item {
                            Text(
                                "Podobne wystawy",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 20.dp)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                            ) {
                                FilterChip(
                                    selected = showOnlyCurrentSimilar,
                                    onClick = { showOnlyCurrentSimilar = true },
                                    label = { Text("Aktualne") }
                                )
                                FilterChip(
                                    selected = !showOnlyCurrentSimilar,
                                    onClick = { showOnlyCurrentSimilar = false },
                                    label = { Text("Wszystkie") }
                                )
                            }
                        }

                        if (similarExhibitions.isEmpty()) {
                            item {
                                Text(
                                    if (showOnlyCurrentSimilar)"Brak podobnych aktualnych. Zmień na „Wszystkie”, żeby zobaczyć archiwalne."
                                    else "Brak podobnych wystaw.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            val visible = if (showAllSimilar) similarExhibitions
                            else similarExhibitions.take(1)

                            items(visible, key = { "sim_${it.exhibition.id}" }) { rec ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 4.dp)
                                        .clickable { onSelectExhibition(rec.exhibition.id) },
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (!rec.exhibition.imageUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = rec.exhibition.imageUrl,
                                                contentDescription = rec.exhibition.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(60.dp)
                                            )
                                            Spacer(Modifier.width(10.dp))
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                rec.exhibition.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${rec.matchPercent}% trafności",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }

                            if (similarExhibitions.size > 1) {
                                item {
                                    TextButton(
                                        onClick = { showAllSimilar = !showAllSimilar },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            if (showAllSimilar) "Zwiń"
                                            else "Pokaż więcej (${similarExhibitions.size})"
                                        )
                                    }
                                }
                            }
                        }

                        // OPINIE I KOMENTARZE
                        item {
                            Column(
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Opinie i komentarze (${comments.size})",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (comments.isNotEmpty()) {
                                        val avg = comments.map { it.rating }.average()
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Default.Star,
                                                contentDescription = null,
                                                tint = Color(0xFFF59E0B),
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "%.1f / 5".format(avg),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "Twoja ocena:",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            (1..5).forEach { star ->
                                                IconButton(
                                                    onClick = { newRating = star },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (star <= newRating) Icons.Default.Star else Icons.Outlined.StarBorder,
                                                        contentDescription = "$star gwiazdek",
                                                        tint = Color(0xFFF59E0B)
                                                    )
                                                }
                                            }
                                        }

                                        OutlinedTextField(
                                            value = newCommentText,
                                            onValueChange = { newCommentText = it },
                                            placeholder = {
                                                Text("Napisz krótką opinię o wystawie...")
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            minLines = 2,
                                            maxLines = 4
                                        )

                                        Button(
                                            onClick = {
                                                if (newCommentText.isNotBlank()) {
                                                    comments = interactionsManager.addComment(
                                                        exhibitionId = exhibitionId,
                                                        authorName = currentUser?.name ?: "Gość",
                                                        authorEmail = currentUser?.email,
                                                        rating = newRating,
                                                        text = newCommentText
                                                    )
                                                    newCommentText = ""
                                                }
                                            },
                                            enabled = newCommentText.isNotBlank(),
                                            modifier = Modifier.align(Alignment.End),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Dodaj opinię")
                                        }
                                    }
                                }
                            }
                        }

                        if (comments.isEmpty()) {
                            item {
                                Text(
                                    text = "Brak komentarzy — podziel się wrażeniami jako pierwsza osoba!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            items(comments, key = { it.id }) { comment ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = comment.authorName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row {
                                                repeat(comment.rating) {
                                                    Icon(
                                                        Icons.Default.Star,
                                                        contentDescription = null,
                                                        tint = Color(0xFFF59E0B),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                            val canDelete = comment.authorEmail == currentUser?.email
                                            if (canDelete) {
                                                IconButton(
                                                    onClick = {
                                                        comments = interactionsManager.deleteComment(
                                                            exhibitionId,
                                                            comment.id
                                                        )
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.DeleteOutline,
                                                        contentDescription = "Usuń",
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = comment.text,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = comment.createdAt,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showInviteDialog) {
                        val suggestions = listOf(
                            "Dzisiaj po południu",
                            "W ten weekend",
                            "W sobotę o 16:00",
                            "Kiedy masz czas?"
                        )
                        var selectedSlot by remember { mutableStateOf(suggestions[1]) }

                        AlertDialog(
                            onDismissRequest = { showInviteDialog = false },
                            title = { Text("Zaproś na wystawę") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Wybierz propozycję terminu do wiadomości:",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    suggestions.forEach { slot ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectedSlot = slot }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selectedSlot == slot,
                                                onClick = { selectedSlot = slot }
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(slot)
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showInviteDialog = false
                                        val inviteText = buildString {
                                            append("Hej! Wybierzesz się ze mną na wystawę „${exhibition.title}”?\n")
                                            firstGallery?.let {
                                                append("📍 ${it.name}")
                                                if (!it.address.isNullOrBlank()) append(" (${it.address})")
                                                append("\n")
                                            }
                                            append("🗓 Propozycja: $selectedSlot\n")
                                            exhibition.sourceUrl?.takeIf { it.isNotBlank() }?.let {
                                                append("🔗 $it")
                                            }
                                        }
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "Zaproszenie: ${exhibition.title}")
                                            putExtra(Intent.EXTRA_TEXT, inviteText)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, "Wyślij zaproszenie przez")
                                        )
                                    }
                                ) {
                                    Text("Wyślij zaproszenie")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showInviteDialog = false }) {
                                    Text("Anuluj")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}