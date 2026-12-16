package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.VocationalOpsRepository
import com.example.data.firebase.VocationalRepository
import com.example.data.model.SessionTokenClaims
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.RoleOnboardingScreen
import com.example.ui.screens.*
import com.example.ui.theme.VocationalMisTheme
import com.example.ui.viewmodel.SessionGateViewModel
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VocationalMisTheme {
                VocationalMisRoot()
            }
        }
    }
}

@Composable
fun VocationalMisRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedSessionGate(currentUserId = user.uid)
        }
    }
}

@Composable
private fun AuthenticatedSessionGate(currentUserId: String) {
    val gateVm: SessionGateViewModel = viewModel(
        key = "gate_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                SessionGateViewModel(VocationalRepository(db, Firebase.auth), currentUserId)
            }
        }
    )

    val profileState by gateVm.userProfileState.collectAsStateWithLifecycle()
    val jwtSnippet by gateVm.jwtSnippet.collectAsStateWithLifecycle()

    when (val state = profileState) {
        is UiState.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is UiState.Error -> {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Session Error", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        is UiState.Success -> {
            val profile = state.data
            if (profile == null || !profile.active) {
                RoleOnboardingScreen(
                    onActivateAdmin = gateVm::activateDistrictAdmin,
                    onVerifyUdiseMobile = gateVm::verifyUdiseAndMobile
                )
            } else {
                val claims = remember(profile, jwtSnippet) {
                    profile.toSessionClaims(jwtSnippet)
                }
                key("${claims.userId}_${claims.role}_${claims.udiseCode}_${claims.tradeId}") {
                    MainMisShell(claims = claims)
                }
            }
        }
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainMisShell(claims: SessionTokenClaims) {
    val vmKey = "${claims.userId}_${claims.role}_${claims.udiseCode}_${claims.tradeId}"
    val viewModel: VocationalViewModel = viewModel(
        key = vmKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val coreRepo = VocationalRepository(db, Firebase.auth)
                val opsRepo = VocationalOpsRepository(db, Firebase.auth, coreRepo)
                VocationalViewModel(coreRepo, opsRepo, claims)
            }
        }
    )

    val snackbarHostState = remember { SnackbarHostState() }
    val actionMsg by viewModel.actionMessage.collectAsStateWithLifecycle()
    LaunchedEffect(actionMsg) {
        val msg = actionMsg
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    val navTabs = remember {
        listOf(
            NavTab("Overview", Icons.Rounded.Dashboard),
            NavTab("Ops & VT", Icons.Rounded.Engineering),
            NavTab("Students", Icons.Rounded.School),
            NavTab("Lab & Funds", Icons.Rounded.Inventory2),
            NavTab("Comms", Icons.Rounded.Forum)
        )
    }
    var currentTab by remember { mutableIntStateOf(0) }

    BackHandler(enabled = currentTab != 0) {
        currentTab = 0
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Vocational MIS", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = when (claims.role) {
                                    com.example.data.model.UserRole.DISTRICT_ADMIN -> "District Coordinator • All Schools"
                                    com.example.data.model.UserRole.PRINCIPAL -> "Principal • UDISE ${claims.udiseCode}"
                                    com.example.data.model.UserRole.VT -> "VT (${claims.tradeId}) • UDISE ${claims.udiseCode}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        navTabs.forEachIndexed { idx, item ->
                            NavigationBarItem(
                                selected = currentTab == idx,
                                onClick = { currentTab = idx },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_tab_$idx")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail) {
                    NavigationRail {
                        navTabs.forEachIndexed { idx, item ->
                            NavigationRailItem(
                                selected = currentTab == idx,
                                onClick = { currentTab = idx },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label) }
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        0 -> DashboardScreen(viewModel = viewModel, onNavigateTab = { currentTab = it })
                        1 -> OperationsScreen(viewModel = viewModel)
                        2 -> AcademicsScreen(viewModel = viewModel)
                        3 -> ResourcesFinanceScreen(viewModel = viewModel)
                        4 -> CommsProfileScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
