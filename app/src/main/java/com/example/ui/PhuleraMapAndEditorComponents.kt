package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CharacterCatalog
import com.example.engine.StageCompositor
import com.example.model.CharacterAttire
import com.example.model.EditableStageProp
import com.example.model.ManualHandGesture
import com.example.ui.theme.MarigoldPrimary
import com.example.ui.theme.PeacockTeal
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TerracottaSecondary
import com.example.viewmodel.StudioUiState
import kotlin.math.roundToInt

/**
 * Callbacks bundle for the Interactive Scene & Prop Editor (`UpgradedSceneEditorDock`).
 * Keeps `PinnedStagePlayerHeader` call sites compact across both phone & tablet layouts.
 */
data class PhuleraEditorCallbacks(
    val onBeginEditorDrag: () -> Unit = {},
    val onUndoSceneEdit: () -> Unit = {},
    val onResizeEditorActor: (Float, com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = { _, _ -> },
    val onToggleEditorActorSitStand: (com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = {},
    val onSetEditorActorAttire: (CharacterAttire, com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = { _, _ -> },
    val onSetEditorActorGesture: (ManualHandGesture, com.example.engine.CentralDirectorEngine.ResolvedSceneState?) -> Unit = { _, _ -> },
    val onSelectEditorProp: (String?) -> Unit = {},
    val onMoveEditorProp: (String, Float, Float) -> Unit = { _, _, _ -> },
    val onAddEditorProp: (String) -> Unit = {},
    val onResizeEditorProp: (Float) -> Unit = {},
    val onDeleteEditorProp: () -> Unit = {}
)

/**
 * Full Scene & Prop Editor Floating Dock:
 * - Multi-step `Undo` button with live count
 * - Character controls: Drag anywhere, Resize (`- / +`), `Sit / Stand`, `Attire` (7 outfits),
 *   `Gesture` (4 hand modes), Flip Facing, `+ Cast`, Remove
 * - Prop controls: `+ Prop` (Chair, Desk, Tea Cup, Solar Panel, Files, Charpai, Matka, Kettle),
 *   Resize (`- / +`), Delete, drag anywhere on stage
 */
@Composable
fun UpgradedSceneEditorDock(
    state: StudioUiState,
    hitMap: StageCompositor.StageFrameHitMap?,
    onAddCharacter: (String) -> Unit,
    onFlipFacing: () -> Unit,
    onRemoveSelected: () -> Unit,
    onResetAutoLayout: () -> Unit,
    onDoneEditing: () -> Unit,
    editorCallbacks: PhuleraEditorCallbacks
) {
    var expandedPanel by remember { mutableStateOf<String?>(null) } // "cast", "prop", "attire", "gesture"
    val resolvedActors = hitMap?.resolvedState?.activeActors.orEmpty()
    val editableCast = state.activeLine?.customCast
    val customProps = state.activeLine?.customProps.orEmpty()

    val selectedIdx = state.selectedEditorActorIndex?.takeIf { idx ->
        idx in resolvedActors.indices || (editableCast != null && idx in editableCast.indices)
    }
    val selectedMember = selectedIdx?.let { idx -> editableCast?.getOrNull(idx) }
    val selectedActor = selectedIdx?.let { idx -> resolvedActors.getOrNull(idx) }
    val selectedActorName = when {
        selectedActor != null -> selectedActor.rig.name
        selectedMember != null -> CharacterCatalog.findById(selectedMember.name, state.customRigs).name
        else -> null
    }
    val selectedProp = state.selectedEditorPropId?.let { id -> customProps.firstOrNull { it.id == id } }
    val isSittingNow = selectedMember?.isSitting ?: selectedActor?.isSitting ?: false
    val currentScalePct = ((selectedMember?.scale ?: selectedActor?.scaleMultiplier ?: 1.0f) * 100f).roundToInt()
    val currentAttire = selectedMember?.attire ?: selectedActor?.attire ?: CharacterAttire.DEFAULT
    val currentGesture = selectedMember?.handGesture ?: selectedActor?.manualHandGesture ?: ManualHandGesture.IDLE_STILL

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, MarigoldPrimary.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .testTag("scene_editor_floating_dock")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Undo + Active Selection Label + Add Cast + Add Prop + Done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Undo button with count badge
                Surface(
                    onClick = editorCallbacks.onUndoSceneEdit,
                    enabled = state.editorUndoCount > 0,
                    shape = RoundedCornerShape(7.dp),
                    color = if (state.editorUndoCount > 0) MarigoldPrimary.copy(alpha = 0.18f) else StudioSurfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (state.editorUndoCount > 0) MarigoldPrimary else StudioOutline
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_undo_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo last scene edit",
                            tint = if (state.editorUndoCount > 0) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (state.editorUndoCount > 0) "Undo (${state.editorUndoCount})" else "Undo",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.editorUndoCount > 0) MarigoldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Current selection status pill
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = StudioSurfaceVariant,
                    border = BorderStroke(1.dp, StudioOutline)
                ) {
                    Text(
                        text = when {
                            selectedProp != null -> "Prop: ${EditableStageProp.displayNameFor(selectedProp.propType)} (${(selectedProp.scale * 100).roundToInt()}%)"
                            selectedActorName != null -> "$selectedActorName • $currentScalePct%${if (isSittingNow) " • Seated" else ""}"
                            else -> "Tap character or prop to drag"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selectedProp != null) PeacockTeal else MarigoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }

                // + Cast
                Surface(
                    onClick = { expandedPanel = if (expandedPanel == "cast") null else "cast" },
                    shape = RoundedCornerShape(7.dp),
                    color = if (expandedPanel == "cast") PeacockTeal else PeacockTeal.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_add_character_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = "Add Character",
                            tint = if (expandedPanel == "cast") Color(0xFF041A1C) else PeacockTeal,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "+ Cast",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (expandedPanel == "cast") Color(0xFF041A1C) else PeacockTeal
                        )
                    }
                }

                // + Prop
                Surface(
                    onClick = { expandedPanel = if (expandedPanel == "prop") null else "prop" },
                    shape = RoundedCornerShape(7.dp),
                    color = if (expandedPanel == "prop") PeacockTeal else PeacockTeal.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_add_prop_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Prop",
                            tint = if (expandedPanel == "prop") Color(0xFF041A1C) else PeacockTeal,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "+ Prop",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (expandedPanel == "prop") Color(0xFF041A1C) else PeacockTeal
                        )
                    }
                }

                // Reset Auto
                Surface(
                    onClick = onResetAutoLayout,
                    shape = RoundedCornerShape(7.dp),
                    color = StudioSurfaceVariant,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_reset_layout_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset Layout",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Done
                Surface(
                    onClick = onDoneEditing,
                    shape = RoundedCornerShape(7.dp),
                    color = SuccessGreen,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("editor_done_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Done Editing",
                            tint = Color(0xFF061B0D),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Done",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF061B0D)
                        )
                    }
                }
            }

            // Row 2: Contextual Controls for Selected Prop OR Selected Character
            if (selectedProp != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { editorCallbacks.onResizeEditorProp(-0.12f) },
                        shape = RoundedCornerShape(7.dp),
                        color = StudioSurfaceVariant,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_prop_size_minus_button")
                    ) {
                        Text(
                            text = "Size -",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        onClick = { editorCallbacks.onResizeEditorProp(0.12f) },
                        shape = RoundedCornerShape(7.dp),
                        color = StudioSurfaceVariant,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_prop_size_plus_button")
                    ) {
                        Text(
                            text = "Size +",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        onClick = editorCallbacks.onDeleteEditorProp,
                        shape = RoundedCornerShape(7.dp),
                        color = TerracottaSecondary.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, TerracottaSecondary.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_prop_delete_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Prop",
                                tint = TerracottaSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Delete Prop",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = TerracottaSecondary
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasActor = selectedIdx != null
                    // Resize - / +
                    Surface(
                        onClick = { editorCallbacks.onResizeEditorActor(-0.08f, hitMap?.resolvedState) },
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = StudioSurfaceVariant,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_actor_size_minus_button")
                    ) {
                        Text(
                            text = "Size -",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (hasActor) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        onClick = { editorCallbacks.onResizeEditorActor(0.08f, hitMap?.resolvedState) },
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = StudioSurfaceVariant,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_actor_size_plus_button")
                    ) {
                        Text(
                            text = "Size +",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (hasActor) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        )
                    }

                    // Sit / Stand Toggle
                    Surface(
                        onClick = { editorCallbacks.onToggleEditorActorSitStand(hitMap?.resolvedState) },
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = if (isSittingNow) MarigoldPrimary.copy(alpha = 0.22f) else StudioSurfaceVariant,
                        border = BorderStroke(1.dp, if (isSittingNow) MarigoldPrimary else StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_sit_stand_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.EventSeat,
                                contentDescription = if (isSittingNow) "Stand Up" else "Sit Down",
                                tint = if (isSittingNow) MarigoldPrimary else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isSittingNow) "Stand" else "Sit",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isSittingNow) MarigoldPrimary else Color.White
                            )
                        }
                    }

                    // Attire Selector Toggle
                    Surface(
                        onClick = { expandedPanel = if (expandedPanel == "attire") null else "attire" },
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = if (expandedPanel == "attire" || currentAttire != CharacterAttire.DEFAULT) {
                            MarigoldPrimary.copy(alpha = 0.22f)
                        } else StudioSurfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (expandedPanel == "attire" || currentAttire != CharacterAttire.DEFAULT) MarigoldPrimary else StudioOutline
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_attire_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Checkroom,
                                contentDescription = "Change Attire",
                                tint = MarigoldPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (currentAttire == CharacterAttire.DEFAULT) "Attire" else currentAttire.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MarigoldPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Hand Gesture Selector Toggle
                    Surface(
                        onClick = { expandedPanel = if (expandedPanel == "gesture") null else "gesture" },
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = if (expandedPanel == "gesture" || currentGesture != ManualHandGesture.IDLE_STILL) {
                            PeacockTeal.copy(alpha = 0.22f)
                        } else StudioSurfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (expandedPanel == "gesture" || currentGesture != ManualHandGesture.IDLE_STILL) PeacockTeal else StudioOutline
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_gesture_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PanTool,
                                contentDescription = "Set Hand Gesture",
                                tint = PeacockTeal,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (currentGesture == ManualHandGesture.IDLE_STILL) "Hands: Still" else currentGesture.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PeacockTeal,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Flip Facing
                    Surface(
                        onClick = onFlipFacing,
                        enabled = hasActor,
                        shape = RoundedCornerShape(7.dp),
                        color = StudioSurfaceVariant,
                        border = BorderStroke(1.dp, StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_flip_facing_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = "Flip Facing",
                                tint = MarigoldPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Flip",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }

                    // Remove Character
                    val canRemove = hasActor && resolvedActors.size > 1
                    Surface(
                        onClick = onRemoveSelected,
                        enabled = canRemove,
                        shape = RoundedCornerShape(7.dp),
                        color = if (canRemove) TerracottaSecondary.copy(alpha = 0.16f) else StudioSurfaceVariant,
                        border = BorderStroke(1.dp, if (canRemove) TerracottaSecondary.copy(alpha = 0.6f) else StudioOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_remove_character_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Remove Character",
                                tint = if (canRemove) TerracottaSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Remove",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (canRemove) TerracottaSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Expandable Sub-Panel: + Cast / + Prop / Attire / Hand Gesture
            AnimatedVisibility(
                visible = expandedPanel != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = StudioOutline.copy(alpha = 0.55f))
                    when (expandedPanel) {
                        "cast" -> {
                            val quickCastIds = listOf(
                                "banrakas", "sachiv_ji", "pradhan_ji", "prahlad", "vikas",
                                "manju_devi", "kranti_devi", "binod", "madhav", "mla_chandra", "police_inspector"
                            )
                            val allRigs = (quickCastIds.map { CharacterCatalog.findById(it, state.customRigs) } + state.customRigs)
                                .distinctBy { it.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                allRigs.forEach { rig ->
                                    Surface(
                                        onClick = {
                                            onAddCharacter(rig.id)
                                            expandedPanel = null
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = StudioSurface,
                                        border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("editor_pick_char_${rig.id}")
                                    ) {
                                        Text(
                                            text = "+ ${rig.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        "prop" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                EditableStageProp.CATALOG_ITEMS.forEach { (typeId, label) ->
                                    Surface(
                                        onClick = {
                                            editorCallbacks.onAddEditorProp(typeId)
                                            expandedPanel = null
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = StudioSurface,
                                        border = BorderStroke(1.dp, PeacockTeal.copy(alpha = 0.65f)),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("editor_pick_prop_$typeId")
                                    ) {
                                        Text(
                                            text = "+ $label",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = PeacockTeal,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        "attire" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CharacterAttire.entries.forEach { attire ->
                                    val selected = attire == currentAttire
                                    Surface(
                                        onClick = {
                                            editorCallbacks.onSetEditorActorAttire(attire, hitMap?.resolvedState)
                                            expandedPanel = null
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = if (selected) MarigoldPrimary else StudioSurface,
                                        border = BorderStroke(1.dp, if (selected) MarigoldPrimary else StudioOutline),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("editor_attire_${attire.id}")
                                    ) {
                                        Text(
                                            text = attire.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) Color(0xFF1A1200) else Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        "gesture" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ManualHandGesture.entries.forEach { gesture ->
                                    val selected = gesture == currentGesture
                                    Surface(
                                        onClick = {
                                            editorCallbacks.onSetEditorActorGesture(gesture, hitMap?.resolvedState)
                                            expandedPanel = null
                                        },
                                        shape = RoundedCornerShape(7.dp),
                                        color = if (selected) PeacockTeal else StudioSurface,
                                        border = BorderStroke(1.dp, if (selected) PeacockTeal else StudioOutline),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("editor_gesture_${gesture.id}")
                                    ) {
                                        Text(
                                            text = gesture.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) Color(0xFF041A1C) else Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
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
