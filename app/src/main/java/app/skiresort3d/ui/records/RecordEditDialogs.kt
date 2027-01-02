package app.skiresort3d.ui.records

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.OnlineBlueBg
import java.util.Locale

data class RecordMetaEditResult(
    val title: String,
    val category: String,
    val resortId: String?,
    val regionName: String?,
    val locationLabel: String?,
    val notes: String?,
)

@Composable
fun RecordCategoryLocationDialog(
    dialogTitle: String,
    isBatchMode: Boolean,
    initialTitle: String,
    initialCategory: String,
    initialResortId: String?,
    initialRegionName: String?,
    initialLocationLabel: String?,
    initialNotes: String?,
    resorts: List<ResortItem>,
    localeCode: String,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: (RecordMetaEditResult) -> Unit,
) {
    val org = strings.recordsOrg
    var titleText by remember(initialTitle) { mutableStateOf(initialTitle) }
    var category by remember(initialCategory) {
        mutableStateOf(RecordCategory.normalize(initialCategory, initialResortId))
    }
    var selectedResortId by remember(initialResortId) { mutableStateOf(initialResortId) }
    var regionText by remember(initialRegionName) { mutableStateOf(initialRegionName.orEmpty()) }
    var locationText by remember(initialLocationLabel) { mutableStateOf(initialLocationLabel.orEmpty()) }
    var notesText by remember(initialNotes) { mutableStateOf(initialNotes.orEmpty()) }
    var resortQuery by remember { mutableStateOf("") }

    val filteredResorts = remember(resorts, resortQuery, localeCode) {
        val q = resortQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            resorts.take(30)
        } else {
            resorts.filter { r ->
                r.nameZh.lowercase(Locale.ROOT).contains(q) ||
                    r.nameJa.lowercase(Locale.ROOT).contains(q) ||
                    r.nameEn.lowercase(Locale.ROOT).contains(q) ||
                    r.regionName.lowercase(Locale.ROOT).contains(q) ||
                    r.id.lowercase(Locale.ROOT).contains(q)
            }.take(30)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = dialogTitle,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!isBatchMode) {
                    OutlinedTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { Text(org.fieldTitleLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    text = org.fieldCategoryLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineMuted,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = category == RecordCategory.RESORT_3D,
                        onClick = { category = RecordCategory.RESORT_3D },
                        leadingIcon = { Icon(Icons.Rounded.DownhillSkiing, null, Modifier.size(16.dp)) },
                        label = { Text(org.categoryResort3d, fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                    )
                    FilterChip(
                        selected = category == RecordCategory.EXPLORE,
                        onClick = {
                            category = RecordCategory.EXPLORE
                            selectedResortId = null
                        },
                        leadingIcon = { Icon(Icons.Rounded.Hiking, null, Modifier.size(16.dp)) },
                        label = { Text(org.categoryExploreShort, fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                    )
                }

                if (category == RecordCategory.RESORT_3D && resorts.isNotEmpty()) {
                    Text(
                        text = org.fieldResortLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlpineMuted,
                    )
                    OutlinedTextField(
                        value = resortQuery,
                        onValueChange = { resortQuery = it },
                        placeholder = { Text(org.fieldResortSearchHint, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(16.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AlpineBorder),
                        color = Color.White,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                    ) {
                        LazyColumn {
                            item(key = "__none__") {
                                val isSelected = selectedResortId == null
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedResortId = null }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = org.fieldResortNone,
                                        fontSize = 12.sp,
                                        color = AlpineMuted,
                                    )
                                    if (isSelected) {
                                        Icon(Icons.Rounded.Check, null, tint = AlpineBlue, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            items(filteredResorts, key = { it.id }) { resort ->
                                val isSelected = selectedResortId == resort.id
                                Surface(
                                    color = if (isSelected) OnlineBlueBg else Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedResortId = resort.id
                                            regionText = resort.regionName
                                            locationText = resort.displayName(localeCode)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = resort.displayName(localeCode),
                                                fontSize = 13.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = AlpineInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (resort.regionName.isNotBlank()) {
                                                Text(
                                                    text = resort.regionName,
                                                    fontSize = 11.sp,
                                                    color = AlpineMuted,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Icon(Icons.Rounded.Check, null, tint = AlpineBlue, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = regionText,
                    onValueChange = { regionText = it },
                    label = { Text(org.fieldRegionLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = locationText,
                    onValueChange = { locationText = it },
                    label = { Text(org.fieldLocationLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!isBatchMode) {
                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        label = { Text(org.fieldNotesLabel) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        RecordMetaEditResult(
                            title = titleText.trim(),
                            category = category,
                            resortId = if (category == RecordCategory.RESORT_3D) selectedResortId else null,
                            regionName = regionText.trim().takeIf { it.isNotEmpty() },
                            locationLabel = locationText.trim().takeIf { it.isNotEmpty() },
                            notes = notesText.trim().takeIf { it.isNotEmpty() },
                        ),
                    )
                },
            ) {
                Text(strings.saveBtn, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelBtn)
            }
        },
    )
}
