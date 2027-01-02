package app.skiresort3d.ui.team

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Upgrade
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.service.TeamLocationPublishPolicy
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.team.GroupRecordingSession
import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.data.team.MemberTrackSummary
import app.skiresort3d.data.team.TeamBackendMode
import app.skiresort3d.data.team.TeamInfo
import app.skiresort3d.data.team.TeamMember
import app.skiresort3d.data.team.TeamQrHelper
import app.skiresort3d.data.team.TeamRules
import app.skiresort3d.data.team.TeamSharedRoute
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.records.formatDist
import app.skiresort3d.ui.records.formatEle
import app.skiresort3d.ui.records.formatSpeed
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrangeBg
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.theme.OnlineBlueBg
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamScreen(
    uiState: TeamUiState,
    userLocation: UserLocation?,
    savedRoutes: List<RouteEntity>,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onSignInDemo: (String) -> Unit,
    onSignInGoogle: () -> Unit = {},
    onSignOut: () -> Unit,
    onCreateTeam: (String) -> Unit,
    onJoinTeam: (String) -> Unit,
    onSelectTeam: (String) -> Unit = {},
    onScanQrToJoin: () -> Unit = {},
    onLeaveTeam: () -> Unit,
    onDisbandTeam: () -> Unit,
    onShareInvite: () -> Unit,
    onToggleSharing: (Boolean, Int, Int) -> Unit,
    onTransferCaptain: (String) -> Unit,
    onKickMember: (String, Boolean) -> Unit,
    onOpenNiseko3d: () -> Unit,
    onOpenExploreMap: () -> Unit,
    onPublishRoute: (RouteEntity) -> Unit,
    onNavigateTeamRoute: (TeamSharedRoute) -> Unit,
    onSaveTeamRouteCopy: (TeamSharedRoute) -> Unit,
    onBumpTeamRoute: (TeamSharedRoute) -> Unit,
    onSetActiveTeamRoute: (String?) -> Unit,
    onDeleteTeamRoute: (String) -> Unit,
    onStartGroupSession: (String, String) -> Unit,
    onToggleGroupConsent: (String, Boolean) -> Unit,
    onStopAndMergeSession: () -> Unit,
    onOpenMultiReplay: (GroupRecordingSession, Set<String>?) -> Unit,
    onShareMergedGpx: (GroupRecordingSession) -> Unit,
    onShareMemberGpx: (GroupRecordingSession, MemberTrackSummary) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit,
    onRopeToast: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    var showPublishPicker by remember { mutableStateOf(false) }
    var showAddTeamDialog by remember { mutableStateOf(false) }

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
                    Text(
                        text = strings.teamTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                    )
                    Surface(
                        color = if (uiState.backendMode == TeamBackendMode.FIREBASE) OfflineGreenBg else BcOrangeBg,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = if (uiState.backendMode == TeamBackendMode.FIREBASE) strings.teamFirebaseLiveBadge else strings.teamDemoBadge,
                            color = if (uiState.backendMode == TeamBackendMode.FIREBASE) OfflineGreen else Color(0xFF9A5200),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            },
            actions = {
                if (uiState.isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                }
                if (uiState.user != null) {
                    TextButton(onClick = onSignOut) {
                        Text(strings.teamSignOutBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
        )

        when {
            uiState.user == null -> SignedOutContent(
                backendMode = uiState.backendMode,
                strings = strings,
                onSignInDemo = onSignInDemo,
                onSignInGoogle = onSignInGoogle,
                onRopeToast = onRopeToast,
            )

            uiState.team == null -> NoTeamContent(
                userName = uiState.user.displayName,
                isDemo = uiState.backendMode == TeamBackendMode.DEMO,
                strings = strings,
                onCreateTeam = onCreateTeam,
                onJoinTeam = onJoinTeam,
                onScanQrToJoin = onScanQrToJoin,
                onRopeToast = onRopeToast,
            )

            else -> {
                TeamSwitcherBar(
                    joinedTeams = uiState.joinedTeams,
                    activeTeam = uiState.team,
                    strings = strings,
                    onSelectTeam = onSelectTeam,
                    onAddOrJoinClick = { showAddTeamDialog = true },
                )

                TabRow(selectedTabIndex = selectedSubTab, containerColor = Color.White) {
                    listOf(strings.teamSubTabSquad, strings.teamSubTabRoutes, strings.teamSubTabRides).forEachIndexed { idx, label ->
                        Tab(
                            selected = selectedSubTab == idx,
                            onClick = { selectedSubTab = idx },
                            text = {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedSubTab == idx) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                when (selectedSubTab) {
                    0 -> SquadTabContent(
                        uiState = uiState,
                        userLocation = userLocation,
                        unitSystem = unitSystem,
                        strings = strings,
                        onShareInvite = onShareInvite,
                        onToggleSharing = onToggleSharing,
                        onTransferCaptain = onTransferCaptain,
                        onKickMember = onKickMember,
                        onLeaveTeam = onLeaveTeam,
                        onDisbandTeam = onDisbandTeam,
                        onOpenNiseko3d = onOpenNiseko3d,
                        onOpenExploreMap = onOpenExploreMap,
                        onRopeToast = onRopeToast,
                    )
                    1 -> TeamRoutesTabContent(
                        uiState = uiState,
                        strings = strings,
                        onOpenPublishPicker = { showPublishPicker = true },
                        onNavigateRoute = onNavigateTeamRoute,
                        onSaveCopy = onSaveTeamRouteCopy,
                        onBumpVersion = onBumpTeamRoute,
                        onSetActive = onSetActiveTeamRoute,
                        onDeleteRoute = onDeleteTeamRoute,
                    )
                    2 -> GroupRidesTabContent(
                        uiState = uiState,
                        unitSystem = unitSystem,
                        strings = strings,
                        onStartSession = onStartGroupSession,
                        onToggleConsent = onToggleGroupConsent,
                        onStopAndMerge = onStopAndMergeSession,
                        onOpenMultiReplay = onOpenMultiReplay,
                        onShareMergedGpx = onShareMergedGpx,
                        onShareMemberGpx = onShareMemberGpx,
                        onDeleteSession = onDeleteSession,
                    )
                }
            }
        }
    }

    if (showAddTeamDialog) {
        AddOrJoinTeamDialog(
            isDemo = uiState.backendMode == TeamBackendMode.DEMO,
            strings = strings,
            onDismiss = { showAddTeamDialog = false },
            onCreateTeam = { name ->
                showAddTeamDialog = false
                onCreateTeam(name)
            },
            onJoinTeam = { code ->
                showAddTeamDialog = false
                onJoinTeam(code)
            },
            onScanQrToJoin = {
                showAddTeamDialog = false
                onScanQrToJoin()
            },
        )
    }

    if (showPublishPicker) {
        AlertDialog(
            onDismissRequest = { showPublishPicker = false },
            title = { Text(strings.teamPublishRouteBtn, fontWeight = FontWeight.Bold) },
            text = {
                if (savedRoutes.isEmpty()) {
                    Text(strings.emptyRoutesBody, fontSize = 13.sp, color = AlpineMuted)
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        savedRoutes.forEach { r ->
                            Surface(
                                color = AlpineIce,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPublishPicker = false
                                        onPublishRoute(r)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(r.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlpineInk)
                                        Text(r.activityType.uppercase(), fontSize = 10.sp, color = AlpineBlue, fontWeight = FontWeight.Bold)
                                    }
                                    Icon(Icons.Rounded.Add, contentDescription = null, tint = AlpineBlue)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPublishPicker = false }) { Text(strings.cancelBtn) }
            },
        )
    }
}

@Composable
private fun TeamSwitcherBar(
    joinedTeams: List<TeamInfo>,
    activeTeam: TeamInfo,
    strings: AppStrings,
    onSelectTeam: (String) -> Unit,
    onAddOrJoinClick: () -> Unit,
) {
    val displayTeams = remember(joinedTeams, activeTeam) {
        joinedTeams.ifEmpty { listOf(activeTeam) }
    }
    Surface(
        color = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(displayTeams, key = { it.id }) { squad ->
                FilterChip(
                    selected = squad.id == activeTeam.id,
                    onClick = { onSelectTeam(squad.id) },
                    label = {
                        Text(
                            text = "${squad.name} (${squad.members.size})",
                            fontSize = 12.sp,
                            fontWeight = if (squad.id == activeTeam.id) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item(key = "add_or_join_squad") {
                AssistChip(
                    onClick = onAddOrJoinClick,
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = AlpineBlue,
                        )
                    },
                    label = {
                        Text(
                            text = strings.teamAddOrJoinBtn,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlpineBlue,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun AddOrJoinTeamDialog(
    isDemo: Boolean,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onCreateTeam: (String) -> Unit,
    onJoinTeam: (String) -> Unit,
    onScanQrToJoin: () -> Unit,
) {
    var teamName by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.teamAddOrJoinTitle, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(strings.teamCreateBtn, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlpineInk)
                OutlinedTextField(
                    value = teamName,
                    onValueChange = { teamName = it },
                    label = { Text(strings.teamNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onCreateTeam(teamName.ifBlank { "Alpine Squad" }) },
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.teamCreateBtn, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(2.dp))
                Text(strings.teamJoinBtn, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlpineInk)
                OutlinedTextField(
                    value = inviteCode,
                    onValueChange = { inviteCode = it.uppercase().take(32) },
                    label = { Text(strings.teamInviteCodeLabel) },
                    supportingText = if (isDemo) { { Text("Demo code: ${TeamRules.DEMO_INVITE_CODE}") } } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onJoinTeam(inviteCode) },
                        enabled = inviteCode.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(strings.teamJoinBtn, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Button(
                        onClick = onScanQrToJoin,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = strings.teamScanQrBtn, modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelBtn) }
        },
    )
}

@Composable
private fun SignedOutContent(
    backendMode: TeamBackendMode,
    strings: AppStrings,
    onSignInDemo: (String) -> Unit,
    onSignInGoogle: () -> Unit,
    onRopeToast: (String) -> Unit,
) {
    var name by remember { mutableStateOf("CheAn") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, AlpineBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = AlpineBlue, modifier = Modifier.size(44.dp))
                Text(strings.teamTitle, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk)
                Text(
                    text = if (backendMode == TeamBackendMode.FIREBASE) {
                        "Sign in with Google to create or join a live squad, share real-time locations, sync team routes, and merge group rides."
                    } else {
                        strings.teamDemoHint
                    },
                    fontSize = 13.sp,
                    color = AlpineMuted,
                    lineHeight = 19.sp,
                )
                if (backendMode == TeamBackendMode.FIREBASE) {
                    Button(
                        onClick = onSignInGoogle,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign in with Google", fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.teamDisplayNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onSignInDemo(name.trim().ifBlank { "Rider" }) },
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.teamSignInBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        BleSafetyRopeCard(
            defaultCode = null,
            defaultTeamName = null,
            defaultMemberName = name.trim().ifBlank { "Skier" },
            strings = strings,
            onToast = onRopeToast,
        )
    }
}

@Composable
private fun NoTeamContent(
    userName: String,
    isDemo: Boolean,
    strings: AppStrings,
    onCreateTeam: (String) -> Unit,
    onJoinTeam: (String) -> Unit,
    onScanQrToJoin: () -> Unit,
    onRopeToast: (String) -> Unit,
) {
    var teamName by remember { mutableStateOf("Niseko Powder Crew") }
    var inviteCode by remember { mutableStateOf(if (isDemo) TeamRules.DEMO_INVITE_CODE else "") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                text = "${strings.teamWelcomePrefix} $userName",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineMuted,
            )
        }
        item {
            BleSafetyRopeCard(
                defaultCode = null,
                defaultTeamName = teamName,
                defaultMemberName = userName,
                strings = strings,
                onToast = onRopeToast,
            )
        }
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.teamCreateBtn, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AlpineInk)
                    OutlinedTextField(
                        value = teamName,
                        onValueChange = { teamName = it },
                        label = { Text(strings.teamNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onCreateTeam(teamName) },
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.teamCreateBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.teamJoinBtn, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AlpineInk)
                    OutlinedTextField(
                        value = inviteCode,
                        onValueChange = { inviteCode = it.uppercase().take(32) },
                        label = { Text(strings.teamInviteCodeLabel) },
                        supportingText = if (isDemo) { { Text("Demo code: ${TeamRules.DEMO_INVITE_CODE}") } } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { onJoinTeam(inviteCode) },
                        enabled = inviteCode.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.teamJoinBtn, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onScanQrToJoin,
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.teamScanQrBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SquadTabContent(
    uiState: TeamUiState,
    userLocation: UserLocation?,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onShareInvite: () -> Unit,
    onToggleSharing: (Boolean, Int, Int) -> Unit,
    onTransferCaptain: (String) -> Unit,
    onKickMember: (String, Boolean) -> Unit,
    onLeaveTeam: () -> Unit,
    onDisbandTeam: () -> Unit,
    onOpenNiseko3d: () -> Unit,
    onOpenExploreMap: () -> Unit,
    onRopeToast: (String) -> Unit,
) {
    val team = uiState.team ?: return
    var intervalSec by remember(team.id) {
        mutableIntStateOf(
            if (uiState.sharingState.isSharing) uiState.sharingState.intervalSec
            else TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC,
        )
    }
    var autoStopMin by remember(team.id) {
        mutableIntStateOf(if (uiState.sharingState.isSharing) uiState.sharingState.autoStopMinutes else 120)
    }
    LaunchedEffect(
        uiState.sharingState.isSharing,
        uiState.sharingState.intervalSec,
        uiState.sharingState.autoStopMinutes,
    ) {
        if (uiState.sharingState.isSharing) {
            intervalSec = uiState.sharingState.intervalSec
            autoStopMin = uiState.sharingState.autoStopMinutes
        }
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    var showQrDialog by remember { mutableStateOf(false) }
    var confirmLeave by remember(team.id) { mutableStateOf(false) }
    var confirmDisband by remember(team.id) { mutableStateOf(false) }
    var confirmTransferMember by remember(team.id) { mutableStateOf<TeamMember?>(null) }
    var confirmKickMember by remember(team.id) { mutableStateOf<Pair<TeamMember, Boolean>?>(null) }
    val locByUid = remember(uiState.liveLocations) { uiState.liveLocations.associateBy { it.uid } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Team header + invite code
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(team.name, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk)
                            Text(
                                text = "${team.members.size} / ${TeamRules.MAX_MEMBERS} · ${team.inviteCode}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlpineBlue,
                            )
                        }
                        IconButton(onClick = { showQrDialog = true }) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = strings.teamShowQrBtn, tint = AlpineBlue)
                        }
                        IconButton(onClick = onShareInvite) {
                            Icon(Icons.Rounded.Share, contentDescription = strings.teamShareInviteBtn, tint = AlpineBlue)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onOpenNiseko3d,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Landscape, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.tabResorts, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenExploreMap,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Map, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.tabExplore, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Offline BLE Safety Rope card (works with zero cell signal)
        item {
            BleSafetyRopeCard(
                defaultCode = team.inviteCode,
                defaultTeamName = team.name,
                defaultMemberName = uiState.user?.displayName ?: "Skier",
                strings = strings,
                onToast = onRopeToast,
            )
        }

        // Live Location Sharing card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, AlpineBorder),
            ) {
                val isSharingThisTeam = uiState.sharingState.isSharing && uiState.sharingState.teamId == team.id
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = if (isSharingThisTeam) OfflineGreen else AlpineMuted,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.teamLiveSharingTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AlpineInk)
                            Text(
                                text = if (isSharingThisTeam) "ON · ${uiState.sharingState.intervalSec}s" else "OFF",
                                fontSize = 11.sp,
                                color = if (isSharingThisTeam) OfflineGreen else AlpineMuted,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Switch(
                            checked = isSharingThisTeam,
                            onCheckedChange = { onToggleSharing(it, intervalSec, autoStopMin) },
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Interval", fontSize = 11.sp, color = AlpineMuted, modifier = Modifier.width(62.dp))
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TeamLocationPublishPolicy.INTERVAL_OPTIONS_SEC.forEach { sec ->
                                    FilterChip(
                                        selected = intervalSec == sec,
                                        onClick = {
                                            intervalSec = sec
                                            if (uiState.sharingState.isSharing) {
                                                onToggleSharing(true, sec, autoStopMin)
                                            }
                                        },
                                        label = { Text("${sec}s", fontSize = 11.sp) },
                                    )
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Auto-off", fontSize = 11.sp, color = AlpineMuted, modifier = Modifier.width(62.dp))
                            listOf(0 to "∞", 60 to "1h", 120 to "2h", 240 to "4h").forEach { (mins, lbl) ->
                                FilterChip(
                                    selected = autoStopMin == mins,
                                    onClick = {
                                        autoStopMin = mins
                                        if (uiState.sharingState.isSharing) {
                                            onToggleSharing(true, intervalSec, mins)
                                        }
                                    },
                                    label = { Text(lbl, fontSize = 11.sp) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Members list
        items(team.members, key = { it.uid }) { member ->
            MemberRowCard(
                member = member,
                liveLoc = locByUid[member.uid],
                userLocation = userLocation,
                nowMs = nowMs,
                isSelf = member.uid == uiState.user?.uid,
                viewerIsCaptain = uiState.isCaptain,
                unitSystem = unitSystem,
                strings = strings,
                onTransferCaptain = { confirmTransferMember = member },
                onKick = { blacklist -> confirmKickMember = member to blacklist },
            )
        }

        // Leave / Disband actions
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                OutlinedButton(
                    onClick = { confirmLeave = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.teamLeaveBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (uiState.isCaptain) {
                    Button(
                        onClick = { confirmDisband = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Delete, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.teamDisbandBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        val inviteLink = remember(team.inviteCode) { TeamRules.buildInviteLink(team.inviteCode) }
        val qrBitmap = remember(inviteLink) {
            runCatching { TeamQrHelper.generateQrBitmap(inviteLink, 512) }.getOrNull()
        }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text(strings.teamQrDialogTitle, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (qrBitmap != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, AlpineBorder),
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = strings.teamQrDialogTitle,
                                modifier = Modifier.size(220.dp).padding(10.dp),
                            )
                        }
                    }
                    Text(
                        text = team.inviteCode,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineBlue,
                        letterSpacing = 3.sp,
                    )
                    Text(
                        text = strings.teamQrDialogHint,
                        fontSize = 12.sp,
                        color = AlpineMuted,
                        lineHeight = 18.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showQrDialog = false
                        onShareInvite()
                    },
                ) {
                    Text(strings.teamShareInviteBtn, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showQrDialog = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(strings.teamLeaveBtn, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Leave \"${team.name}\"?",
                    fontSize = 13.sp,
                    color = AlpineMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeave = false
                        onLeaveTeam()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                ) {
                    Text(strings.teamLeaveBtn, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    if (confirmDisband) {
        AlertDialog(
            onDismissRequest = { confirmDisband = false },
            title = { Text(strings.teamDisbandBtn, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Disband \"${team.name}\"? This will remove the team, invite code, and shared routes/sessions for all members.",
                    fontSize = 13.sp,
                    color = AlpineMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisband = false
                        onDisbandTeam()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                ) {
                    Text(strings.teamDisbandBtn, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisband = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    confirmTransferMember?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmTransferMember = null },
            title = { Text("Transfer Captain", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Transfer captaincy of \"${team.name}\" to ${target.displayName}?",
                    fontSize = 13.sp,
                    color = AlpineMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmTransferMember = null
                        onTransferCaptain(target.uid)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                ) {
                    Text("Transfer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmTransferMember = null }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    confirmKickMember?.let { (target, blacklist) ->
        AlertDialog(
            onDismissRequest = { confirmKickMember = null },
            title = { Text(if (blacklist) "Remove & Block" else "Remove Member", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (blacklist) {
                        "Remove ${target.displayName} and block them from rejoining \"${team.name}\"?"
                    } else {
                        "Remove ${target.displayName} from \"${team.name}\"?"
                    },
                    fontSize = 13.sp,
                    color = AlpineMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmKickMember = null
                        onKickMember(target.uid, blacklist)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                ) {
                    Text(if (blacklist) "Block" else "Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmKickMember = null }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }
}

@Composable
private fun MemberRowCard(
    member: TeamMember,
    liveLoc: LiveMemberLocation?,
    userLocation: UserLocation?,
    nowMs: Long,
    isSelf: Boolean,
    viewerIsCaptain: Boolean,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onTransferCaptain: () -> Unit,
    onKick: (Boolean) -> Unit,
) {
    val dotColor = remember(member.colorHex) {
        runCatching { Color(android.graphics.Color.parseColor(member.colorHex)) }.getOrDefault(AlpineBlue)
    }
    val ageMs = liveLoc?.takeIf { it.updatedAtMs > 0L }?.let { (nowMs - it.updatedAtMs).coerceAtLeast(0L) }
    val staleText = when {
        ageMs == null -> "Offline"
        ageMs < 90_000L -> "Live"
        else -> "${(ageMs / 60_000L).coerceAtLeast(1L)}m ago"
    }
    val distText = if (liveLoc != null && userLocation != null && !isSelf) {
        val d = GeoUtils.haversineDistanceKm(userLocation.lat, userLocation.lon, liveLoc.lat, liveLoc.lon)
        GeoUtils.formatDistance(d, unitSystem)
    } else null

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, AlpineBorder),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(14.dp).clip(CircleShape).background(dotColor),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isSelf) "${member.displayName} (You)" else member.displayName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = AlpineInk,
                    )
                    if (member.isCaptain) {
                        Surface(color = OnlineBlueBg, shape = RoundedCornerShape(6.dp)) {
                            Text(strings.teamCaptainBadge, color = AlpineBlue, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                        }
                    }
                }
                Text(
                    text = listOfNotNull(staleText, distText).joinToString(" · "),
                    fontSize = 11.sp,
                    color = if (staleText == "Live") OfflineGreen else AlpineMuted,
                    fontWeight = if (staleText == "Live") FontWeight.SemiBold else FontWeight.Normal,
                )
            }
            if (viewerIsCaptain && !isSelf) {
                IconButton(onClick = onTransferCaptain, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = "Transfer Captain", tint = AlpineBlue, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onKick(false) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.PersonRemove, contentDescription = "Kick", tint = AlpineMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onKick(true) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Block, contentDescription = "Block", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun TeamRoutesTabContent(
    uiState: TeamUiState,
    strings: AppStrings,
    onOpenPublishPicker: () -> Unit,
    onNavigateRoute: (TeamSharedRoute) -> Unit,
    onSaveCopy: (TeamSharedRoute) -> Unit,
    onBumpVersion: (TeamSharedRoute) -> Unit,
    onSetActive: (String?) -> Unit,
    onDeleteRoute: (String) -> Unit,
) {
    val activeRouteId = uiState.team?.activeRouteId
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (uiState.isCaptain) {
            item {
                Button(
                    onClick = onOpenPublishPicker,
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.teamPublishRouteBtn, fontWeight = FontWeight.Bold)
                }
            }
        }
        items(uiState.teamRoutes, key = { it.id }) { route ->
            val isActive = route.id == activeRouteId
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) AlpineBlue else AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isActive) {
                            Icon(Icons.Rounded.Star, null, tint = AlpineBlue, modifier = Modifier.size(16.dp))
                        }
                        Text(route.title, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = AlpineInk, modifier = Modifier.weight(1f))
                        Surface(color = OnlineBlueBg, shape = RoundedCornerShape(6.dp)) {
                            Text("v${route.version}", color = AlpineBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                    Text(
                        text = "${route.activityType.uppercase()} · ${route.waypoints.size} pts · ${route.updatedByName}",
                        fontSize = 11.sp,
                        color = AlpineMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onNavigateRoute(route) },
                            colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Navigation, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.navStartBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onSaveCopy(route) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(16.dp))
                        }
                        if (uiState.isCaptain) {
                            OutlinedButton(
                                onClick = { onBumpVersion(route) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Rounded.Upgrade, contentDescription = "Bump v+1", Modifier.size(16.dp))
                            }
                            if (!isActive) {
                                OutlinedButton(
                                    onClick = { onSetActive(route.id) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Rounded.Star, contentDescription = "Set Active", Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { onDeleteRoute(route.id) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupRidesTabContent(
    uiState: TeamUiState,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onStartSession: (String, String) -> Unit,
    onToggleConsent: (String, Boolean) -> Unit,
    onStopAndMerge: () -> Unit,
    onOpenMultiReplay: (GroupRecordingSession, Set<String>?) -> Unit,
    onShareMergedGpx: (GroupRecordingSession) -> Unit,
    onShareMemberGpx: (GroupRecordingSession, MemberTrackSummary) -> Unit,
    onDeleteSession: (String) -> Unit,
) {
    var sessionTitle by remember { mutableStateOf("Morning Powder Lap") }
    var replayPickerSession by remember(uiState.team?.id) { mutableStateOf<GroupRecordingSession?>(null) }
    var selectedReplayUids by remember(uiState.team?.id) { mutableStateOf<Set<String>>(emptySet()) }
    val active = uiState.activeSession
    val myOptedIn = active?.consentedUids?.contains(uiState.user?.uid) == true

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, if (active != null) Color(0xFFDC2626) else AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active == null) {
                        if (uiState.isCaptain) {
                            Text(strings.teamStartGroupRecBtn, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AlpineInk)
                            OutlinedTextField(
                                value = sessionTitle,
                                onValueChange = { sessionTitle = it },
                                label = { Text(strings.planRouteTitleLabel) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = { onStartSession(sessionTitle, "ski") },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.FiberManualRecord, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.teamStartGroupRecBtn, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Text(
                                text = strings.teamStartGroupRecBtn,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = AlpineInk,
                            )
                            Text(
                                text = strings.teamCaptainOnlyHint,
                                fontSize = 12.sp,
                                color = AlpineMuted,
                            )
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.FiberManualRecord, null, tint = Color(0xFFDC2626), modifier = Modifier.size(14.dp))
                            Text(active.title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AlpineInk, modifier = Modifier.weight(1f))
                            Text("${active.consentedUids.size} opted in", fontSize = 11.sp, color = OfflineGreen, fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(strings.teamConsentLabel, fontSize = 12.sp, color = AlpineInk, modifier = Modifier.weight(1f))
                            Switch(checked = myOptedIn, onCheckedChange = { onToggleConsent(active.id, it) })
                        }
                        if (uiState.isCaptain) {
                            Button(
                                onClick = onStopAndMerge,
                                colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Stop, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.teamStopMergeBtn, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        items(uiState.completedSessions, key = { it.id }) { sess ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, AlpineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sess.title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AlpineInk, modifier = Modifier.weight(1f))
                        if (uiState.isCaptain) {
                            IconButton(onClick = { onDeleteSession(sess.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = AlpineMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    sess.memberSummaries.forEach { ms ->
                        val color = remember(ms.colorHex) {
                            runCatching { Color(android.graphics.Color.parseColor(ms.colorHex)) }.getOrDefault(AlpineBlue)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                            Text(ms.displayName, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AlpineInk, modifier = Modifier.width(62.dp), maxLines = 1)
                            Text(formatDist(ms.distanceM, unitSystem), fontSize = 11.sp, color = AlpineInk, modifier = Modifier.weight(1f))
                            Text("-${formatEle(ms.verticalDropM, unitSystem)}", fontSize = 11.sp, color = AlpineMuted)
                            Text(formatSpeed(ms.maxSpeedKmh, unitSystem), fontSize = 11.sp, color = AlpineBlue, fontWeight = FontWeight.SemiBold)
                            Surface(color = AlpineIce, shape = RoundedCornerShape(6.dp)) {
                                Text(ms.sourceLabel, fontSize = 9.sp, color = AlpineMuted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                            }
                            if (ms.gpxContent.isNotBlank() || sess.mergedGpx.isNotBlank()) {
                                IconButton(
                                    onClick = { onShareMemberGpx(sess, ms) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = strings.teamExportMemberGpxDesc,
                                        tint = AlpineBlue,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (sess.memberSummaries.isEmpty()) {
                        Text(
                            text = "No GPS points recorded",
                            fontSize = 12.sp,
                            color = AlpineMuted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            enabled = sess.memberSummaries.isNotEmpty(),
                            onClick = {
                                if (sess.memberSummaries.size > 1) {
                                    selectedReplayUids = sess.memberSummaries.map { it.uid }.toSet()
                                    replayPickerSession = sess
                                } else {
                                    onOpenMultiReplay(sess, null)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.teamMultiReplayBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            enabled = sess.memberSummaries.isNotEmpty() && sess.mergedGpx.isNotBlank(),
                            onClick = { onShareMergedGpx(sess) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.exportGpxBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    replayPickerSession?.let { sess ->
        val allUids = sess.memberSummaries.map { it.uid }.toSet()
        val allSelected = selectedReplayUids.size == allUids.size && allUids.isNotEmpty()
        AlertDialog(
            onDismissRequest = { replayPickerSession = null },
            title = { Text(strings.teamReplaySelectMembersTitle, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(sess.title, fontSize = 12.sp, color = AlpineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                selectedReplayUids = if (allSelected) emptySet() else allUids
                            },
                        ) {
                            Text(
                                text = if (allSelected) strings.teamClearSelectionBtn else strings.teamSelectAllBtn,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    sess.memberSummaries.forEach { ms ->
                        val checked = ms.uid in selectedReplayUids
                        val color = remember(ms.colorHex) {
                            runCatching { Color(android.graphics.Color.parseColor(ms.colorHex)) }.getOrDefault(AlpineBlue)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedReplayUids = if (checked) selectedReplayUids - ms.uid else selectedReplayUids + ms.uid
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedReplayUids = if (isChecked) selectedReplayUids + ms.uid else selectedReplayUids - ms.uid
                                },
                            )
                            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                            Text(ms.displayName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AlpineInk, modifier = Modifier.weight(1f), maxLines = 1)
                            Text(formatDist(ms.distanceM, unitSystem), fontSize = 11.sp, color = AlpineMuted)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedReplayUids.isNotEmpty(),
                    onClick = {
                        val chosen = selectedReplayUids
                        replayPickerSession = null
                        onOpenMultiReplay(sess, chosen)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                ) {
                    Text(strings.teamStartReplayBtn, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { replayPickerSession = null }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }
}
