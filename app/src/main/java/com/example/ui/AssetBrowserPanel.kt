package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AssetRegistry
import com.example.data.CustomAssetRepository
import com.example.data.VillagePackAsset
import com.example.data.VillagePackRepository
import com.example.engine.CharacterRigRenderer
import com.example.model.ArtifactAsset
import com.example.model.AssetCategory
import com.example.model.CharacterRig
import com.example.model.CustomAssetMotionPreset
import com.example.model.CustomStageAsset
import com.example.model.Emotion
import com.example.model.LightingMode
import com.example.model.MouthShape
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
fun AssetBrowserPanel(
    state: StudioUiState,
    onSelectCategory: (AssetCategory) -> Unit,
    onSearchChange: (String) -> Unit,
    onAddCharacter: (CharacterRig) -> Unit,
    onImportChromaToonsJson: () -> Unit,
    onImportSfxBundleZip: () -> Unit,
    onSelectBackground: (String) -> Unit,
    onSelectLighting: (LightingMode) -> Unit,
    onSelectProp: (String) -> Unit,
    onSelectEffect: (String) -> Unit,
    onPreviewSfx: (String) -> Unit,
    onPendingCustomAssetIdChange: (String) -> Unit = {},
    onPendingCustomMotionChange: (CustomAssetMotionPreset) -> Unit = {},
    onUploadCustomAsset: () -> Unit = {},
    onUpdateCustomAssetMotion: (String, CustomAssetMotionPreset) -> Unit = { _, _ -> },
    onRemoveCustomAsset: (String) -> Unit = {},
    onExportLearnedAssets: () -> Unit = {},
    onToggleAutoBuildOnJsonLoad: (Boolean) -> Unit = {},
    onAutoBuildMissingAssets: () -> Unit = {},
    onRegenerateAssetWithAi: (String, String, String) -> Unit = { _, _, _ -> },
    onOverrideCustomAsset: (String, String) -> Unit = { _, _ -> },
    onImportVillagePackJson: () -> Unit = {},
    onClearVillagePack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header with 10,000+ Artifact Registry Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("2D Rig & Asset Registry", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${state.allCharacters.size} Modular Rigs • Tap any asset to apply live",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StudioSurfaceElevated
                ) {
                    Text(
                        text = "${String.format("%,d", state.totalIndexedArtifacts)}+ ASSETS",
                        style = MaterialTheme.typography.labelSmall,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Category Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssetCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = state.selectedAssetCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(cat.label, maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MarigoldPrimary,
                            selectedLabelColor = Color(0xFF1A1200)
                        ),
                        modifier = Modifier.testTag("asset_cat_${cat.name.lowercase()}")
                    )
                }
            }

            // Search Input
            OutlinedTextField(
                value = state.assetSearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search 50 villagers, backgrounds, props, SFX...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("asset_search_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MarigoldPrimary,
                    unfocusedBorderColor = StudioOutline,
                    focusedContainerColor = StudioObsidian,
                    unfocusedContainerColor = StudioObsidian
                )
            )

            val query = state.assetSearchQuery.trim()

            // Self-Building AI Asset Forge Scanner Card
            AutoAssetForgeCard(
                state = state,
                onToggleAutoBuild = onToggleAutoBuildOnJsonLoad,
                onAutoBuildNow = onAutoBuildMissingAssets,
                onRegenerateAsset = onRegenerateAssetWithAi,
                onOverridePng = onOverrideCustomAsset
            )

            // 3D Village Pack Importer Card (.json -> IndexedDB offline store + 2-column thumbnail grid)
            VillagePackImporterCard(
                state = state,
                query = query,
                onImportClick = onImportVillagePackJson,
                onClearPack = onClearVillagePack,
                onAttachAsset = onSelectProp,
                onSelectPackBg = onSelectBackground
            )

            // Unified "✨ Auto-Designed & Saved Assets" Library (always accessible in Assets tab!)
            CustomPngSvgImporterCard(
                state = state,
                query = query,
                onAssetIdChange = onPendingCustomAssetIdChange,
                onMotionChange = onPendingCustomMotionChange,
                onUploadClick = onUploadCustomAsset,
                onAttachCustomAsset = onSelectProp,
                onUpdateAssetMotion = onUpdateCustomAssetMotion,
                onRemoveAsset = onRemoveCustomAsset,
                onExportLibrary = onExportLearnedAssets,
                onRegenerateAsset = onRegenerateAssetWithAi,
                onOverridePng = onOverrideCustomAsset
            )

            when (state.selectedAssetCategory) {
                AssetCategory.CHARACTERS -> {
                    OutlinedButton(
                        onClick = onImportChromaToonsJson,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_chromatoons_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Import ChromaToons Rig (.json)",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (state.rigImportStatus != null) {
                        Text(
                            text = state.rigImportStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = PeacockTeal
                        )
                    }

                    val filteredChars = remember(state.allCharacters, query) {
                        if (query.isBlank()) state.allCharacters
                        else state.allCharacters.filter {
                            it.name.contains(query, ignoreCase = true) ||
                                it.role.contains(query, ignoreCase = true) ||
                                it.archetype.contains(query, ignoreCase = true)
                        }
                    }

                    // 2-column visual character grid
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredChars.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { rig ->
                                    val inScene = state.activeScene?.charactersPresent?.any { it.characterId == rig.id } == true
                                    CharacterRigTile(
                                        rig = rig,
                                        isInScene = inScene,
                                        onClick = { onAddCharacter(rig) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                AssetCategory.BACKGROUNDS -> {
                    // Lighting Layer Switcher (Day / Evening / Night / Rain)
                    Text(
                        text = "SCENE LIGHTING LAYER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LightingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.activeScene?.lighting == mode,
                                onClick = { onSelectLighting(mode) },
                                label = { Text(mode.label, maxLines = 1, softWrap = false) },
                                leadingIcon = { Icon(Icons.Default.WbSunny, null, modifier = Modifier.size(14.dp)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PeacockTeal,
                                    selectedLabelColor = Color(0xFF00201D)
                                ),
                                modifier = Modifier.testTag("lighting_${mode.name.lowercase()}")
                            )
                        }
                    }

                    val items = remember(query) {
                        AssetRegistry.backgrounds.filter {
                            query.isBlank() || it.name.contains(query, true) || it.tags.any { t -> t.contains(query, true) }
                        }
                    }
                    items.forEach { asset ->
                        AssetArtifactRow(
                            asset = asset,
                            isActive = state.activeScene?.backgroundId == asset.id,
                            actionLabel = "Apply Set",
                            onClick = { onSelectBackground(asset.id) }
                        )
                    }
                }

                AssetCategory.PROPS -> {
                    Text(
                        text = "BUILT-IN STAGE & HAND PROPS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val items = remember(query) {
                        AssetRegistry.props.filter {
                            query.isBlank() || it.name.contains(query, true) || it.tags.any { t -> t.contains(query, true) }
                        }
                    }
                    items.forEach { asset ->
                        val isActive = state.activeLine?.propId.equals(asset.id, ignoreCase = true) ||
                            state.activeLine?.stageObjects?.any { it.equals(asset.id, ignoreCase = true) } == true ||
                            state.activeScene?.stageObjects?.any { it.equals(asset.id, ignoreCase = true) } == true
                        AssetArtifactRow(
                            asset = asset,
                            isActive = isActive,
                            actionLabel = "Attach",
                            onClick = { onSelectProp(asset.id) }
                        )
                    }
                }

                AssetCategory.EFFECTS -> {
                    OutlinedButton(
                        onClick = onImportSfxBundleZip,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_sfx_bundle_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Import SFX & CameraFX Bundle (.zip)",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.bundleImportStatus != null) {
                        Text(
                            text = state.bundleImportStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = PeacockTeal
                        )
                    }

                    val items = remember(query) {
                        AssetRegistry.effects.filter {
                            query.isBlank() || it.name.contains(query, true) || it.tags.any { t -> t.contains(query, true) }
                        }
                    }
                    items.forEach { asset ->
                        val active = state.activeScene?.weatherEffect.equals(asset.id, true) ||
                            state.activeCameraCue.id.equals(asset.id, true)
                        AssetArtifactRow(
                            asset = asset,
                            isActive = active,
                            actionLabel = "Apply FX",
                            onClick = { onSelectEffect(asset.id) }
                        )
                    }
                }

                AssetCategory.SFX -> {
                    OutlinedButton(
                        onClick = onImportSfxBundleZip,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_sfx_zip_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Import Custom SFX WAV Bundle (.zip)",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.bundleImportStatus != null) {
                        Text(
                            text = state.bundleImportStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = PeacockTeal
                        )
                    }

                    val items = remember(query) {
                        AssetRegistry.sfx.filter {
                            query.isBlank() || it.name.contains(query, true) || it.tags.any { t -> t.contains(query, true) }
                        }
                    }
                    items.forEach { asset ->
                        AssetArtifactRow(
                            asset = asset,
                            isActive = state.activeLine?.sfxId == asset.id,
                            actionLabel = "Play SFX",
                            isSfx = true,
                            onClick = { onPreviewSfx(asset.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterRigTile(
    rig: CharacterRig,
    isInScene: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isInScene) Color(0xFF2B233D) else StudioSurfaceVariant,
        border = BorderStroke(1.dp, if (isInScene) MarigoldPrimary else StudioOutline),
        modifier = modifier.testTag("character_card_${rig.id}")
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Live miniature 2D rigged bust portrait rendered on Canvas!
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(StudioObsidian)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        CharacterRigRenderer.drawCharacterPortrait(
                            canvas = canvas.nativeCanvas,
                            rig = rig,
                            cx = size.width * 0.5f,
                            cy = size.height * 0.54f,
                            scale = size.width / 155f,
                            emotion = Emotion.DEADPAN,
                            mouthShape = MouthShape.REST
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rig.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = rig.role,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isInScene) "ON STAGE" else if (rig.isCustomImported) "IMPORTED" else "ADD TO SCENE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isInScene) MarigoldPrimary else PeacockTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AssetArtifactRow(
    asset: ArtifactAsset,
    isActive: Boolean,
    actionLabel: String,
    isSfx: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) Color(0xFF28223C) else StudioSurfaceVariant,
        border = BorderStroke(1.dp, if (isActive) MarigoldPrimary else StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("asset_item_${asset.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(asset.previewColorHex)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSfx) Icons.Default.PlayCircleOutline else Icons.Default.AddCircleOutline,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = asset.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "+${asset.variantCount} vars",
                        style = MaterialTheme.typography.labelSmall,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = asset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isActive) MarigoldPrimary else StudioSurfaceElevated
            ) {
                Text(
                    text = if (isActive) "Active" else actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) Color(0xFF1A1200) else MarigoldPrimary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun CustomPngSvgImporterCard(
    state: StudioUiState,
    query: String,
    onAssetIdChange: (String) -> Unit,
    onMotionChange: (CustomAssetMotionPreset) -> Unit,
    onUploadClick: () -> Unit,
    onAttachCustomAsset: (String) -> Unit,
    onUpdateAssetMotion: (String, CustomAssetMotionPreset) -> Unit,
    onRemoveAsset: (String) -> Unit,
    onExportLibrary: () -> Unit,
    onRegenerateAsset: (String, String, String) -> Unit,
    onOverridePng: (String, String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (state.customAssets.isNotEmpty()) PeacockTeal.copy(alpha = 0.65f) else StudioOutline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("learned_assets_section")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MarigoldPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "✨ Auto-Designed & Saved Assets",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Missing Director JSON IDs auto-generate SVG vectors & persist in GramToon_LearnedAssets",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StudioSurfaceElevated,
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("saved_assets_count_badge")
                ) {
                    Text(
                        text = "Saved Assets: ${state.customAssets.size}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (state.isAutoDesigningAssets || !state.autoAssetDesignStatus.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StudioObsidian,
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isAutoDesigningAssets) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = PeacockTeal
                            )
                        }
                        Text(
                            text = state.autoAssetDesignStatus ?: "Auto-Designing missing assets...",
                            style = MaterialTheme.typography.bodySmall,
                            color = PeacockTeal
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.pendingCustomAssetId,
                onValueChange = onAssetIdChange,
                label = { Text("Custom Asset ID (e.g. drone, railway_station)") },
                placeholder = { Text("Leave blank to use file name") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_asset_id_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MarigoldPrimary,
                    unfocusedBorderColor = StudioOutline,
                    focusedContainerColor = StudioObsidian,
                    unfocusedContainerColor = StudioObsidian
                )
            )

            Text(
                text = "MOTION PRESET",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CustomAssetMotionPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = state.pendingCustomMotionPreset == preset,
                        onClick = { onMotionChange(preset) },
                        label = { Text(preset.label, maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PeacockTeal,
                            selectedLabelColor = Color(0xFF00201D)
                        ),
                        modifier = Modifier.testTag("motion_preset_${preset.id}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onUploadClick,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("upload_custom_asset_button")
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "+ Upload .png/.svg",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (state.customAssets.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onExportLibrary,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("export_learned_assets_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Export SVG Library",
                            tint = PeacockTeal,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Export Library",
                            color = PeacockTeal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (!state.customAssetImportStatus.isNullOrBlank()) {
                Text(
                    text = state.customAssetImportStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = PeacockTeal
                )
            }

            val visibleCustom = remember(state.customAssets, query) {
                if (query.isBlank()) state.customAssets
                else state.customAssets.filter {
                    it.assetId.contains(query, ignoreCase = true) ||
                        it.displayName.contains(query, ignoreCase = true) ||
                        it.assetCategoryTag.contains(query, ignoreCase = true) ||
                        it.fileName.contains(query, ignoreCase = true)
                }
            }

            visibleCustom.forEach { asset ->
                val isAttached = state.activeLine?.stageObjects?.any { it.equals(asset.assetId, true) } == true ||
                    state.activeLine?.propId.equals(asset.assetId, true) ||
                    state.activeScene?.stageObjects?.any { it.equals(asset.assetId, true) } == true ||
                    state.activeScene?.backgroundId.equals(asset.assetId, true)
                CustomStageAssetRow(
                    asset = asset,
                    isAttached = isAttached,
                    isRegenerating = state.regeneratingAssetId == CustomAssetRepository.normalizeAssetId(asset.assetId),
                    onToggleAttach = { onAttachCustomAsset(asset.assetId) },
                    onCycleMotion = {
                        val presets = CustomAssetMotionPreset.entries
                        val nextIdx = (presets.indexOf(asset.motionPreset) + 1) % presets.size
                        onUpdateAssetMotion(asset.assetId, presets[nextIdx])
                    },
                    onRegenerateAi = {
                        onRegenerateAsset(asset.assetId, asset.displayName, asset.assetCategoryTag)
                    },
                    onOverridePng = {
                        onOverridePng(asset.assetId, asset.assetCategoryTag)
                    },
                    onDelete = { onRemoveAsset(asset.assetId) }
                )
            }
        }
    }
}

@Composable
private fun CustomStageAssetRow(
    asset: CustomStageAsset,
    isAttached: Boolean,
    isRegenerating: Boolean = false,
    onToggleAttach: () -> Unit,
    onCycleMotion: () -> Unit,
    onRegenerateAi: () -> Unit = {},
    onOverridePng: () -> Unit = {},
    onDelete: () -> Unit
) {
    val bmp = remember(asset.assetId, asset.localFilePath, isRegenerating) {
        CustomAssetRepository.getCachedBitmap(asset.assetId)
    }

    Surface(
        onClick = onToggleAttach,
        shape = RoundedCornerShape(10.dp),
        color = if (isAttached) Color(0xFF28223C) else StudioObsidian,
        border = BorderStroke(1.dp, if (isAttached) MarigoldPrimary else StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("custom_asset_card_${asset.assetId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioSurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = asset.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp)
                        )
                    } else {
                        Text(
                            text = if (asset.isBlueprint) "2.5D" else if (asset.isSvg) "SVG" else "PNG",
                            style = MaterialTheme.typography.labelSmall,
                            color = PeacockTeal
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset.assetId,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isAttached) MarigoldPrimary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${asset.assetCategoryTag} • ${asset.sourceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (asset.isLearnedAsset) PeacockTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    onClick = onCycleMotion,
                    shape = RoundedCornerShape(8.dp),
                    color = StudioSurfaceElevated,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("custom_asset_motion_${asset.assetId}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text(
                            text = asset.motionPreset.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = PeacockTeal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_custom_asset_${asset.assetId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete custom asset ${asset.assetId}",
                        tint = TerracottaSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onRegenerateAi,
                    enabled = !isRegenerating,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("regenerate_asset_${asset.assetId}")
                ) {
                    if (isRegenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MarigoldPrimary)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Regenerate with AI", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onOverridePng,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("override_asset_${asset.assetId}")
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Override PNG", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AutoAssetForgeCard(
    state: StudioUiState,
    onToggleAutoBuild: (Boolean) -> Unit,
    onAutoBuildNow: () -> Unit,
    onRegenerateAsset: (String, String, String) -> Unit,
    onOverridePng: (String, String) -> Unit
) {
    val missingCount = state.missingAssetSpecs.size
    val activeSceneTokens = remember(state.activeScene, state.activeLine) {
        val list = linkedSetOf<Pair<String, String>>()
        state.activeScene?.backgroundId?.takeIf { it.isNotBlank() }?.let { list.add(it to "bg") }
        state.activeScene?.stageObjects?.forEach { if (it.isNotBlank()) list.add(it to "stage_object") }
        state.activeLine?.stageObjects?.forEach { if (it.isNotBlank()) list.add(it to "stage_object") }
        state.activeLine?.propId?.takeIf { it.isNotBlank() && !it.equals("none", true) }?.let { list.add(it to "prop") }
        list.toList()
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (missingCount > 0) MarigoldPrimary.copy(alpha = 0.85f) else PeacockTeal.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_asset_forge_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Self-Building AI Asset Forge",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "2.5D/3D procedural + OpenRouter blueprint builder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (missingCount > 0) MarigoldPrimary.copy(alpha = 0.2f) else PeacockTeal.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, if (missingCount > 0) MarigoldPrimary else PeacockTeal),
                    modifier = Modifier.testTag("missing_assets_badge")
                ) {
                    Text(
                        text = if (missingCount > 0) "$missingCount New Story Assets Detected" else "All Story Assets Ready",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (missingCount > 0) MarigoldPrimary else PeacockTeal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-Build on JSON Load",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = state.autoBuildOnJsonLoad,
                    onCheckedChange = onToggleAutoBuild,
                    modifier = Modifier.testTag("auto_build_on_json_load_switch")
                )
            }

            Button(
                onClick = onAutoBuildNow,
                enabled = missingCount > 0 && !state.isAutoDesigningAssets,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MarigoldPrimary,
                    contentColor = Color(0xFF1A1200)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("auto_build_missing_assets_button")
            ) {
                if (state.isAutoDesigningAssets) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF1A1200))
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (missingCount > 0) {
                        "Auto-Build Missing Assets with AI ($missingCount)"
                    } else {
                        "Auto-Build Missing Assets with AI"
                    },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.missingAssetSpecs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.missingAssetSpecs.forEach { spec ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = StudioObsidian,
                            border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "${spec.id} (${spec.categoryTag})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MarigoldPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (activeSceneTokens.isNotEmpty()) {
                Text(
                    text = "ACTIVE SCENE ASSETS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                activeSceneTokens.take(6).forEach { (tokId, catTag) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioObsidian)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tokId,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = catTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = PeacockTeal
                            )
                        }
                        IconButton(
                            onClick = { onRegenerateAsset(tokId, tokId.replace('_', ' '), catTag) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scene_regen_$tokId")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Regenerate $tokId with AI",
                                tint = MarigoldPrimary
                            )
                        }
                        IconButton(
                            onClick = { onOverridePng(tokId, catTag) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scene_override_$tokId")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileUpload,
                                contentDescription = "Override $tokId with PNG",
                                tint = PeacockTeal
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VillagePackImporterCard(
    state: StudioUiState,
    query: String,
    onImportClick: () -> Unit,
    onClearPack: () -> Unit,
    onAttachAsset: (String) -> Unit,
    onSelectPackBg: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (state.villagePackAssets.isNotEmpty()) MarigoldPrimary.copy(alpha = 0.65f) else StudioOutline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("village_pack_importer_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null, tint = PeacockTeal, modifier = Modifier.size(18.dp))
                        Text(
                            text = "3D Village Pack Importer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Import phulera_3d_village_pack.json once for offline 2.5D/3D sets & props",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.villagePackAssets.isNotEmpty() || state.villagePackBackgrounds.isNotEmpty()) {
                    IconButton(
                        onClick = onClearPack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clear_village_pack_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear 3D Village Pack",
                            tint = TerracottaSecondary
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onImportClick,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("import_village_pack_button")
            ) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Import 3D Village Pack (.json)",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!state.villagePackImportStatus.isNullOrBlank()) {
                Text(
                    text = state.villagePackImportStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = PeacockTeal
                )
            }

            if (state.villagePackBackgrounds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.villagePackBackgrounds.forEach { bg ->
                        FilterChip(
                            selected = state.activeScene?.backgroundId.equals(bg.id, ignoreCase = true),
                            onClick = { onSelectPackBg(bg.id) },
                            label = { Text(bg.name, maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("village_pack_bg_${bg.id}")
                        )
                    }
                }
            }

            val visibleAssets = remember(state.villagePackAssets, query) {
                if (query.isBlank()) state.villagePackAssets
                else state.villagePackAssets.filter {
                    it.name.contains(query, true) ||
                        it.id.contains(query, true) ||
                        it.category.contains(query, true) ||
                        it.slot.contains(query, true)
                }
            }

            if (visibleAssets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleAssets.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { packAsset ->
                                VillagePackAssetTile(
                                    asset = packAsset,
                                    isActive = state.activeLine?.stageObjects?.any { it.equals(packAsset.id, true) } == true ||
                                        state.activeScene?.stageObjects?.any { it.equals(packAsset.id, true) } == true ||
                                        state.activeLine?.propId.equals(packAsset.id, true),
                                    onClick = { onAttachAsset(packAsset.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VillagePackAssetTile(
    asset: VillagePackAsset,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bmp = remember(asset.id, asset.blueprint.rawJson) {
        VillagePackRepository.getBitmap(asset.id)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) Color(0xFF28223C) else StudioObsidian,
        border = BorderStroke(1.dp, if (isActive) MarigoldPrimary else StudioOutline),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("village_pack_asset_${asset.id}")
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioSurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = asset.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp)
                    )
                } else {
                    Icon(Icons.Default.ViewInAr, contentDescription = null, tint = PeacockTeal, modifier = Modifier.size(20.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${asset.category} • ${asset.slot}",
                    style = MaterialTheme.typography.labelSmall,
                    color = PeacockTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
