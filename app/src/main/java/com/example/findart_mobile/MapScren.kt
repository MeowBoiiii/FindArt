package com.example.findart_mobile

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.util.Locale

data class GalleryMapPin(
    val gallery: Gallery,
    val point: GeoPoint,
    val exhibitions: List<Exhibition>,
    val distanceKm: Float? = null
)

private val WROCLAW_CENTER = GeoPoint(51.1079, 17.0385)

private val ESRI_STREET_SOURCE: OnlineTileSourceBase = object : XYTileSource(
    "EsriWorldStreetMap",
    0,
    19,
    256,
    ".jpg",
    arrayOf(
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/"
    ),
    "© Esri, OpenStreetMap contributors"
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        // ArcGIS używa kolejności z/y/x
        return "$baseUrl$z/$y/$x"
    }
}

private val OSM_DE_SOURCE: OnlineTileSourceBase = object : XYTileSource(
    "OpenStreetMapDE",
    0,
    19,
    256,
    ".png",
    arrayOf(
        "https://tile.openstreetmap.de/"
    ),
    "© OpenStreetMap contributors"
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$z/$x/$y$mImageFilenameEnding"
    }
}

private val KNOWN_WROCLAW_GALLERIES = mapOf(
    "bwa wrocław główny" to GeoPoint(51.0987, 17.0366),
    "bwa główny" to GeoPoint(51.0987, 17.0366),
    "dworzec główny" to GeoPoint(51.0987, 17.0366),
    "dizajn" to GeoPoint(51.1066, 17.0320),
    "sic!" to GeoPoint(51.1023, 17.0419),
    "studio bwa" to GeoPoint(51.1149, 17.0329),
    "galeria studio" to GeoPoint(51.1149, 17.0329),
    "muzeum narodowe" to GeoPoint(51.1107, 17.0478),
    "pawilon czterech kopuł" to GeoPoint(51.1082, 17.0772),
    "muzeum współczesne" to GeoPoint(51.1112, 17.0074),
    "mww" to GeoPoint(51.1112, 17.0074),
    "op enheim" to GeoPoint(51.1095, 17.0289),
    "krupa art" to GeoPoint(51.1099, 17.0310),
    "galeria miejska" to GeoPoint(51.1113, 17.0303),
    "entropia" to GeoPoint(51.1111, 17.0268),
    "neon" to GeoPoint(51.1092, 17.0243),
    "ossolineum" to GeoPoint(51.1134, 17.0360),
    "zajezdnia" to GeoPoint(51.0928, 17.0014),
    "muzeum architektury" to GeoPoint(51.1100, 17.0427)
)

@Suppress("DEPRECATION")
private suspend fun resolveGalleryPoint(context: Context, gallery: Gallery): GeoPoint? =
    withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("findart_geo_cache", Context.MODE_PRIVATE)
        val cacheKey = "${gallery.name}|${gallery.address.orEmpty()}"

        val cachedLat = prefs.getString("${cacheKey}_lat", null)?.toDoubleOrNull()
        val cachedLon = prefs.getString("${cacheKey}_lon", null)?.toDoubleOrNull()
        if (cachedLat != null && cachedLon != null) {
            return@withContext GeoPoint(cachedLat, cachedLon)
        }

        val normalizedName = gallery.name.lowercase()
        KNOWN_WROCLAW_GALLERIES.entries.firstOrNull { (key, _) ->
            normalizedName.contains(key)
        }?.let { return@withContext it.value }

        try {
            val geocoder = Geocoder(context, Locale("pl", "PL"))
            val city = gallery.city?.takeIf { it.isNotBlank() } ?: "Wrocław"
            val queries = listOfNotNull(
                gallery.address?.takeIf { it.isNotBlank() }?.let { "$it, $city, Polska" },
                "${gallery.name}, $city, Polska"
            )
            for (q in queries) {
                val results = geocoder.getFromLocationName(q, 1)
                if (!results.isNullOrEmpty()) {
                    val lat = results[0].latitude
                    val lon = results[0].longitude
                    prefs.edit()
                        .putString("${cacheKey}_lat", lat.toString())
                        .putString("${cacheKey}_lon", lon.toString())
                        .apply()
                    return@withContext GeoPoint(lat, lon)
                }
            }
        } catch (_: Exception) {
        }
        null
    }

@SuppressLint("MissingPermission")
private fun getLastKnownLocation(context: Context): GeoPoint? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    )
    val best = providers
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .minByOrNull { it.accuracy }
    return best?.let { GeoPoint(it.latitude, it.longitude) }
}

private fun distanceKmBetween(a: GeoPoint, b: GeoPoint): Float {
    val result = FloatArray(1)
    Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result)
    return result[0] / 1000f
}

@Composable
fun GalleryMapScreen(
    galleries: List<Gallery>,
    exhibitions: List<Exhibition>,
    currentIds: Set<Int>,
    galleryMap: Map<Int, List<String>>,
    onExhibitionClick: (Int) -> Unit
) {
    val context = LocalContext.current

    var onlyActive by remember { mutableStateOf(true) }
    var useOsmClassic by remember { mutableStateOf(false) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var pins by remember { mutableStateOf<List<GalleryMapPin>>(emptyList()) }
    var resolving by remember { mutableStateOf(true) }
    var selectedPin by remember { mutableStateOf<GalleryMapPin?>(null) }
    var showNearbyList by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        if (granted) {
            userLocation = getLastKnownLocation(context)
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            userLocation = getLastKnownLocation(context)
        }
    }

    LaunchedEffect(galleries, exhibitions, onlyActive, userLocation) {
        resolving = true
        val visibleExhibitions = if (onlyActive) {
            exhibitions.filter { DateHelper.getStatus(it, currentIds) == ExhibitionStatus.CURRENT }
        } else {
            exhibitions
        }

        val resolved = mutableListOf<GalleryMapPin>()
        for (gallery in galleries) {
            val matchingExhibitions = visibleExhibitions.filter { ex ->
                galleryMap[ex.id]?.any { it.equals(gallery.name, ignoreCase = true) } == true
            }
            if (onlyActive && matchingExhibitions.isEmpty()) continue

            val point = resolveGalleryPoint(context, gallery) ?: continue
            val dist = userLocation?.let { distanceKmBetween(it, point) }
            resolved.add(
                GalleryMapPin(
                    gallery = gallery,
                    point = point,
                    exhibitions = matchingExhibitions,
                    distanceKm = dist
                )
            )
        }
        pins = resolved.sortedBy { it.distanceKm ?: Float.MAX_VALUE }
        resolving = false
    }

    val mapView = remember {
        val osmPrefs = context.getSharedPreferences("osmdroid_prefs_v3", Context.MODE_PRIVATE)
        val osmConfig = Configuration.getInstance()
        osmConfig.load(context, osmPrefs)
        osmConfig.userAgentValue = "FindArtWroclaw/1.0 (Android App)"

        val basePath = File(context.cacheDir, "osmdroid_v3")
        val tileCache = File(basePath, "tiles")
        if (!osmPrefs.getBoolean("cache_cleaned_v3", false)) {
            File(context.cacheDir, "osmdroid_v2").deleteRecursively()
            tileCache.deleteRecursively()
            osmPrefs.edit().putBoolean("cache_cleaned_v3", true).apply()
        }
        osmConfig.osmdroidBasePath = basePath
        osmConfig.osmdroidTileCache = tileCache

        MapView(context).apply {
            setTileSource(ESRI_STREET_SOURCE)
            setMultiTouchControls(true)
            controller.setZoom(13.5)
            controller.setCenter(WROCLAW_CENTER)
        }
    }

    LaunchedEffect(useOsmClassic) {
        mapView.setTileSource(
            if (useOsmClassic) OSM_DE_SOURCE else ESRI_STREET_SOURCE
        )
        mapView.invalidate()
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.overlays.clear()

                userLocation?.let { loc ->
                    val meMarker = Marker(view).apply {
                        position = loc
                        title = "Twoja lokalizacja"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    }
                    view.overlays.add(meMarker)
                }

                pins.forEach { pin ->
                    val marker = Marker(view).apply {
                        position = pin.point
                        title = "${pin.gallery.name} (${pin.exhibitions.size})"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        setOnMarkerClickListener { _, _ ->
                            selectedPin = pin
                            showNearbyList = false
                            view.controller.animateTo(pin.point)
                            true
                        }
                    }
                    view.overlays.add(marker)
                }

                view.invalidate()
            }
        )

        // Górny pasek filtrów na mapie
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = onlyActive,
                onClick = { onlyActive = true; selectedPin = null },
                label = { Text("Aktualne") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                )
            )
            FilterChip(
                selected = !onlyActive,
                onClick = { onlyActive = false; selectedPin = null },
                label = { Text("Wszystkie") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                )
            )
            FilterChip(
                selected = showNearbyList,
                onClick = {
                    if (!hasLocationPermission) {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                    showNearbyList = !showNearbyList
                    selectedPin = null
                },
                label = { Text("Obok Ciebie") },
                leadingIcon = { Icon(Icons.Default.Place, null, modifier = Modifier.size(16.dp)) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                )
            )
            Spacer(Modifier.weight(1f))
            SmallFloatingActionButton(
                onClick = { useOsmClassic = !useOsmClassic },
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            ) {
                Icon(Icons.Default.Layers, contentDescription = "Zmień styl mapy")
            }
        }

        FloatingActionButton(
            onClick = {
                if (!hasLocationPermission) {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                } else {
                    val loc = getLastKnownLocation(context)
                    userLocation = loc
                    mapView.controller.animateTo(loc ?: WROCLAW_CENTER)
                    mapView.controller.setZoom(14.5)
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = if (selectedPin != null || showNearbyList) 265.dp else 16.dp),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Icon(Icons.Default.MyLocation, contentDescription = "Moja lokalizacja")
        }

        if (resolving) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Wczytuję lokalizacje galerii...")
                }
            }
        }

        selectedPin?.let { pin ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .heightIn(max = 260.dp),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pin.gallery.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val subtitle = buildString {
                                pin.gallery.address?.let { append(it) }
                                pin.distanceKm?.let {
                                    if (isNotEmpty()) append(" • ")
                                    append("%.1f km stąd".format(it))
                                }
                            }
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        IconButton(onClick = {
                            val uri = Uri.parse(
                                "geo:${pin.point.latitude},${pin.point.longitude}?q=${
                                    Uri.encode(pin.gallery.name)
                                }"
                            )
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }) {
                            Icon(Icons.Default.Directions, contentDescription = "Nawiguj")
                        }

                        IconButton(onClick = { selectedPin = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Zamknij")
                        }
                    }

                    Divider(modifier = Modifier.padding(vertical = 8.dp))

                    if (pin.exhibitions.isEmpty()) {
                        Text(
                            "Brak pasujących wydarzeń w tej galerii.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pin.exhibitions, key = { it.id }) { ex ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onExhibitionClick(ex.id) }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = ex.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val dates = listOfNotNull(
                                            formatDate(ex.startDate),
                                            formatDate(ex.endDate)
                                        ).joinToString(" – ")
                                        if (dates.isNotBlank()) {
                                            Text(
                                                text = dates,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showNearbyList && selectedPin == null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .heightIn(max = 260.dp),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (userLocation != null) "Galerie najbliżej Ciebie" else "Galerie na mapie",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { showNearbyList = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Zamknij")
                        }
                    }

                    if (pins.isEmpty()) {
                        Text(
                            "Nie znaleziono galerii ze współrzędnymi.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pins) { pin ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPin = pin
                                            showNearbyList = false
                                            mapView.controller.animateTo(pin.point)
                                            mapView.controller.setZoom(15.5)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = pin.gallery.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Wydarzeń: ${pin.exhibitions.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        pin.distanceKm?.let { km ->
                                            Text(
                                                text = "%.1f km".format(km),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}