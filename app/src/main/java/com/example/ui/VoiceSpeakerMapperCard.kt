package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CharacterCatalog
import com.example.model.VoiceCluster
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TerracottaSecondary
import com.example.viewmodel.StudioUiState

@Composable
fun VoiceSpeakerMapperCard(
    state: StudioUiState,
    onReassignVoiceCluster: (VoiceCluster, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val mapping = state.voiceSpeakerMapping
    var expandedCluster by remember { mutableStateOf<VoiceCluster?>(null) }
    var characterSearch by remember { mutableStateOf("") }

    val allCharacters = remember(state.customRigs) { state.allCharacters }
    val filteredCharacters = remember(allCharacters, characterSearch) {
        val q = characterSearch.trim()
        if (q.isEmpty()) allCharacters
        else allCharacters.filter { rig ->
            rig.name.contains(q, ignoreCase = true) ||
                rig.role.contains(q, ignoreCase = true) ||
                rig.id.contains(q, ignoreCase = true)
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("voice_speaker_mapper_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + Median F0 Hz readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = PeacockTeal,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice Speaker Mapper (Offline F0)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = mapping.syncModeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (mapping.medianPitchHz > 0f) Color(0xFF0A3330) else StudioSurfaceElevated,
                    border = BorderStroke(1.dp, if (mapping.medianPitchHz > 0f) PeacockTeal else StudioOutline)
                ) {
                    Text(
                        text = if (mapping.medianPitchHz > 0f) {
                            "Median ${mapping.medianPitchHz.toInt()} Hz"
                        } else {
                            "Zero-AI F0"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (mapping.medianPitchHz > 0f) PeacockTeal else MarigoldPrimary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Three detected Pitch Clusters: Voice 1 (Deep), Voice 2 (Mid), Voice 3 (High)
            VoiceCluster.entries.forEach { cluster ->
                val accent = when (cluster) {
                    VoiceCluster.VOICE_A -> MarigoldPrimary
                    VoiceCluster.VOICE_B -> PeacockTeal
                    VoiceCluster.VOICE_C -> TerracottaSecondary
                }
                val stat = mapping.clusterStats.firstOrNull { it.cluster == cluster }
                val assignedId = mapping.characterIdFor(cluster)
                val assignedRig = remember(assignedId, state.customRigs) {
                    CharacterCatalog.findById(assignedId, state.customRigs)
                }
                val isExpanded = expandedCluster == cluster

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioObsidian,
                    border = BorderStroke(
                        width = if (isExpanded) 1.5.dp else 1.dp,
                        color = if (isExpanded) accent else StudioOutline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    expandedCluster = if (isExpanded) null else cluster
                                    characterSearch = ""
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("voice_cluster_${cluster.name.lowercase()}"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color(assignedRig.primaryClothColor)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = assignedRig.name.take(1).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = cluster.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        val metricText = if (stat != null && stat.turnCount > 0) {
                                            val hzPart = if (stat.avgPitchHz > 0f) "${stat.avgPitchHz.toInt()} Hz • " else ""
                                            "$hzPart${stat.turnCount} turns"
                                        } else {
                                            cluster.pitchRule
                                        }
                                        Text(
                                            text = metricText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${assignedRig.name} • ${assignedRig.role}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StudioSurfaceElevated
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (isExpanded) "Done" else "Assign",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accent,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = "Assign character to ${cluster.label}",
                                        tint = accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (isExpanded) {
                            HorizontalDivider(color = StudioOutline)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = characterSearch,
                                    onValueChange = { characterSearch = it },
                                    placeholder = {
                                        Text(
                                            text = "Search all ${allCharacters.size} characters...",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = accent,
                                        unfocusedBorderColor = StudioOutline,
                                        focusedContainerColor = StudioSurface,
                                        unfocusedContainerColor = StudioSurface
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("voice_mapper_search_${cluster.name.lowercase()}")
                                )

                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(vertical = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(filteredCharacters, key = { it.id }) { rig ->
                                        val isSelected = rig.id == assignedId
                                        val usedByOther = VoiceCluster.entries.any { other ->
                                            other != cluster && mapping.characterIdFor(other) == rig.id
                                        }
                                        Surface(
                                            onClick = {
                                                onReassignVoiceCluster(cluster, rig.id)
                                                expandedCluster = null
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSelected) accent.copy(alpha = 0.22f) else StudioSurfaceVariant,
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) accent else StudioOutline
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("voice_pick_${cluster.name.lowercase()}_${rig.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(rig.primaryClothColor)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                                Column {
                                                    Text(
                                                        text = rig.name,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                    Text(
                                                        text = if (usedByOther) "${rig.role} • Other Voice" else rig.role,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        softWrap = false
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
    }
}
