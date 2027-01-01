package app.skiresort3d.ui.resorts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.R
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.model.PrefectureItem
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.repository.PackDownloadStatus
import app.skiresort3d.ui.ResortsUiState
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrange
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.theme.OnlineBlueBg
import coil.compose.AsyncImage
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResortsListScreen(
    state: ResortsUiState,
    strings: AppStrings,
    localeCode: String,
    onSearchChange: (String) -> Unit,
    onTogglePrefecture: (String) -> Unit,
    onToggleExpandAll: () -> Unit,
    onOpenResort: (ResortItem) -> Unit,
    onDownloadPack: (String, () -> Unit) -> Unit,
    onDeletePack: (String) -> Unit,
    onRequestNearestResort: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSearching = state.searchQuery.trim().isNotEmpty()
    var updatePackResort by remember { mutableStateOf<ResortItem?>(null) }
    var deletePackResort by remember { mutableStateOf<ResortItem?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce),
    ) {
        TopAppBar(
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = AlpineIce,
                titleContentColor = AlpineInk,
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.brand_logo),
                        contentDescription = strings.appTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(30.dp),
                    )
                    Text(
                        text = strings.appTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        color = AlpineBlue.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "${state.visibleResortCount}",
                            color = AlpineBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            },
            actions = {
                Surface(
                    onClick = onRequestNearestResort,
                    enabled = !state.isLocating,
                    color = AlpineBlue,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        if (state.isLocating) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = strings.nearestResortBtn,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = if (state.isLocating) strings.locatingLabel else strings.nearestResortBtn,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = AlpineInk,
                    )
                }
            },
        )

        // Search & Expand/Collapse bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = {
                    Text(
                        text = strings.searchPlaceholder,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AlpineMuted,
                    )
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = strings.clearSearch,
                                tint = AlpineMuted,
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    focusedBorderColor = AlpineBlue,
                    unfocusedBorderColor = AlpineBorder,
                ),
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White,
                border = BorderStroke(1.dp, AlpineBorder),
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !isSearching, onClick = onToggleExpandAll),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (state.allExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                        contentDescription = if (state.allExpanded) strings.collapseAll else strings.expandAll,
                        tint = if (isSearching) AlpineMuted.copy(alpha = 0.4f) else AlpineBlue,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (state.filteredGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.noSearchResultsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = AlpineInk,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.noSearchResultsBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlpineMuted,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = state.filteredGroups,
                    key = { it.prefecture.regionName },
                ) { group ->
                    val isExpanded = isSearching || group.prefecture.regionName !in state.collapsedPrefectures
                    PrefectureSection(
                        prefecture = group.prefecture,
                        resorts = group.resorts,
                        distanceByResortId = state.distanceByResortId,
                        packSizesBytes = state.packSizesBytes,
                        downloadedPackIds = state.downloadedPackIds,
                        updatablePackIds = state.updatablePackIds,
                        isExpanded = isExpanded,
                        localeCode = localeCode,
                        unitSystem = state.settings.unitSystem,
                        strings = strings,
                        onToggle = {
                            if (!isSearching) onTogglePrefecture(group.prefecture.regionName)
                        },
                        onResortClick = onOpenResort,
                        onUpdatePack = { resort -> updatePackResort = resort },
                        onDeletePack = { resort -> deletePackResort = resort },
                    )
                }
                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    updatePackResort?.let { resort ->
        val status = state.packDownloadStatuses[resort.id] ?: PackDownloadStatus.Idle
        PackDownloadDialog(
            resort = resort,
            localeCode = localeCode,
            downloadStatus = status,
            sizeBytes = state.packSizesBytes[resort.id],
            isUpdate = true,
            onStartDownload = {
                onDownloadPack(resort.id) {
                    updatePackResort = null
                }
            },
            onDismiss = { updatePackResort = null },
        )
    }

    deletePackResort?.let { resort ->
        val resortName = resort.displayName(localeCode)
        val (title, body, deleteLabel, cancelLabel) = when (localeCode) {
            "ja" -> listOf(
                "オフライン3Dマップを削除",
                "「$resortName」のオフライン3Dマップデータを削除しますか？削除後もいつでも再ダウンロードできます。",
                "削除",
                "キャンセル",
            )
            "en" -> listOf(
                "Delete Offline 3D Map",
                "Delete the offline 3D map pack for $resortName? You can re-download it anytime.",
                "Delete",
                "Cancel",
            )
            else -> listOf(
                "刪除 3D 雪場離線地圖",
                "確定要刪除「$resortName」的 3D 雪場離線地圖嗎？刪除後仍可隨時重新下載。",
                "刪除",
                "取消",
            )
        }
        AlertDialog(
            onDismissRequest = { deletePackResort = null },
            title = { Text(text = title, fontWeight = FontWeight.Bold) },
            text = { Text(text = body) },
            dismissButton = {
                TextButton(onClick = { deletePackResort = null }) {
                    Text(text = cancelLabel)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = resort.id
                        deletePackResort = null
                        onDeletePack(id)
                    },
                ) {
                    Text(
                        text = deleteLabel,
                        color = Color(0xFFDC2626),
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
}

@Composable
private fun PrefectureSection(
    prefecture: PrefectureItem,
    resorts: List<ResortItem>,
    distanceByResortId: Map<String, Double>,
    packSizesBytes: Map<String, Long>,
    downloadedPackIds: Set<String>,
    updatablePackIds: Set<String>,
    isExpanded: Boolean,
    localeCode: String,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onToggle: () -> Unit,
    onResortClick: (ResortItem) -> Unit,
    onUpdatePack: (ResortItem) -> Unit,
    onDeletePack: (ResortItem) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, AlpineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggle),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val prefTitle = prefecture.formatTitle(localeCode)
                    val areaName = prefecture.areaGroupName(localeCode)
                    Text(
                        text = prefTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineInk,
                    )
                    if (!areaName.equals(prefTitle, ignoreCase = true)) {
                        Text(
                            text = areaName,
                            fontSize = 11.sp,
                            color = AlpineMuted,
                        )
                    }
                }
                Surface(
                    color = AlpineBlue.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "${resorts.size}",
                        color = AlpineBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = AlpineMuted,
                )
            }
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                resorts.forEach { resort ->
                    ResortCard(
                        resort = resort,
                        prefecture = prefecture,
                        distanceKm = distanceByResortId[resort.id],
                        localeCode = localeCode,
                        unitSystem = unitSystem,
                        strings = strings,
                        sizeBytes = packSizesBytes[resort.id],
                        isDownloaded = resort.id in downloadedPackIds,
                        hasUpdate = resort.id in updatablePackIds,
                        onClick = { onResortClick(resort) },
                        onUpdatePack = { onUpdatePack(resort) },
                        onDeletePack = { onDeletePack(resort) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ResortCard(
    resort: ResortItem,
    prefecture: PrefectureItem,
    distanceKm: Double?,
    localeCode: String,
    unitSystem: UnitSystem,
    strings: AppStrings,
    sizeBytes: Long?,
    isDownloaded: Boolean,
    hasUpdate: Boolean,
    onClick: () -> Unit,
    onUpdatePack: () -> Unit,
    onDeletePack: () -> Unit,
) {
    val elevationText = formatElevationRange(resort.botEle, resort.topEle, unitSystem)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, AlpineBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFDCE9F3)),
            ) {
                if (resort.imagePath.isNotBlank()) {
                    AsyncImage(
                        model = "file:///android_asset/${resort.imagePath}",
                        contentDescription = resort.displayName(localeCode),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (resort.isBackcountry) {
                    Surface(
                        color = BcOrange,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = strings.bcBadge,
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = resort.displayName(localeCode),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = resort.displaySubtitle(prefecture, localeCode),
                    fontSize = 11.sp,
                    color = AlpineMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (resort.packBundled) OfflineGreenBg else OnlineBlueBg,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        val badgeLabel = if (resort.packBundled) {
                            strings.packReadyBadge
                        } else {
                            val mbStr = sizeBytes?.let { String.format(Locale.US, "%.1f MB", it / (1024.0 * 1024.0)) }
                            if (mbStr != null) {
                                when (localeCode) {
                                    "ja" -> "DL可 ($mbStr)"
                                    "en" -> "Download ($mbStr)"
                                    else -> "可下載 ($mbStr)"
                                }
                            } else {
                                strings.devPackNotBundledBadge
                            }
                        }
                        Text(
                            text = badgeLabel,
                            color = if (resort.packBundled) OfflineGreen else AlpineBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (hasUpdate) {
                        val mbStr = sizeBytes?.let { String.format(Locale.US, "%.1f MB", it / (1024.0 * 1024.0)) }
                        val updateLabel = if (mbStr != null) {
                            when (localeCode) {
                                "ja" -> "更新可 ($mbStr)"
                                "en" -> "Update ($mbStr)"
                                else -> "可更新 ($mbStr)"
                            }
                        } else {
                            when (localeCode) {
                                "ja" -> "更新可"
                                "en" -> "Update"
                                else -> "可更新"
                            }
                        }
                        Surface(
                            color = OnlineBlueBg,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onUpdatePack),
                        ) {
                            Text(
                                text = updateLabel,
                                color = AlpineBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (distanceKm != null) {
                        Surface(
                            color = OnlineBlueBg,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = strings.distanceAway(GeoUtils.formatDistance(distanceKm, unitSystem)),
                                color = AlpineBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        Text(
                            text = elevationText,
                            fontSize = 11.sp,
                            color = AlpineMuted,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (isDownloaded) {
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = when (localeCode) {
                                "ja" -> "削除"
                                "en" -> "Delete"
                                else -> "刪除"
                            },
                            color = AlpineMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onDeletePack)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun formatElevationRange(botM: Double, topM: Double, unitSystem: UnitSystem): String {
    return if (unitSystem == UnitSystem.IMPERIAL) {
        val botFt = (botM * 3.28084).roundToInt()
        val topFt = (topM * 3.28084).roundToInt()
        "$botFt–$topFt ft"
    } else {
        "${botM.roundToInt()}–${topM.roundToInt()} m"
    }
}
