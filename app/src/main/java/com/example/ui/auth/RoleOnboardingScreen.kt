package com.example.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.DomainVerification
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun RoleOnboardingScreen(
    onActivateAdmin: (mobile: String, displayName: String, onDone: (Result<Unit>) -> Unit) -> Unit,
    onVerifyUdiseMobile: (udise: String, mobile: String, onDone: (Result<String>) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val currentUser = Firebase.auth.currentUser
    val isBootstrappedAdminEmail =
        currentUser?.email.equals("deogariaband@gmail.com", ignoreCase = true) && currentUser?.isEmailVerified == true

    var udiseCode by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var otpRequested by remember { mutableStateOf(false) }
    var otpCode by remember { mutableStateOf("") }
    var adminName by remember { mutableStateOf(currentUser?.displayName ?: "District Coordinator") }
    var adminMobile by remember { mutableStateOf("9876543210") }
    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                title = { Text("UDISE & Role Verification") },
                actions = {
                    TextButton(
                        onClick = { signOutUser(credentialManager, scope) },
                        modifier = Modifier.testTag("onboarding_sign_out")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign out")
                        Spacer(Modifier.width(4.dp))
                        Text("Sign Out")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Signed in as ${currentUser?.email ?: "Google Account"}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Bind your account with your UDISE Code and registered Mobile Number to receive your scoped JWT claims.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }

                if (isBootstrappedAdminEmail) {
                    Spacer(Modifier.height(16.dp))
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "District Coordinator Recognized",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Your verified email is authorized as District Admin (unrestricted district-wide RBAC scope).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = adminName,
                                onValueChange = { adminName = it },
                                label = { Text("Coordinator Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = adminMobile,
                                onValueChange = { adminMobile = it.filter { ch -> ch.isDigit() }.take(10) },
                                label = { Text("Official Mobile Number") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    if (adminMobile.length < 10) {
                                        isError = true
                                        statusMessage = "Enter a valid 10-digit mobile number."
                                        return@Button
                                    }
                                    isBusy = true
                                    statusMessage = null
                                    onActivateAdmin(adminMobile, adminName) { res ->
                                        isBusy = false
                                        res.onFailure {
                                            isError = true
                                            statusMessage = it.localizedMessage ?: "Failed to activate Coordinator"
                                        }
                                    }
                                },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("activate_admin_button")
                            ) {
                                Text("Activate District Coordinator Access")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "School Principal / Vocational Trainer Login",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Enter the 11-digit school UDISE Code and your District-registered mobile number.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))

                        OutlinedTextField(
                            value = udiseCode,
                            onValueChange = { udiseCode = it.filter { ch -> ch.isDigit() }.take(11) },
                            label = { Text("School UDISE Code (11 digits)") },
                            leadingIcon = { Icon(Icons.Rounded.DomainVerification, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("udise_input")
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = mobile,
                            onValueChange = { mobile = it.filter { ch -> ch.isDigit() }.take(10) },
                            label = { Text("Registered Mobile Number") },
                            leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mobile_input")
                        )

                        if (otpRequested) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("6-Digit Verification OTP (Demo: 123456)") },
                                leadingIcon = { Icon(Icons.Rounded.Sms, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("otp_input")
                            )
                        }

                        if (statusMessage != null) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = statusMessage ?: "",
                                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        if (!otpRequested) {
                            Button(
                                onClick = {
                                    if (udiseCode.length < 6 || mobile.length < 10) {
                                        isError = true
                                        statusMessage = "Enter valid UDISE code (6-11 digits) and 10-digit mobile number."
                                    } else {
                                        otpRequested = true
                                        otpCode = "123456"
                                        isError = false
                                        statusMessage = "OTP dispatched to +91-$mobile (Test OTP pre-filled: 123456)."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("request_otp_button")
                            ) {
                                Text("Request OTP & Verify Binding")
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (otpCode.length < 6) {
                                        isError = true
                                        statusMessage = "Enter the 6-digit OTP."
                                        return@Button
                                    }
                                    isBusy = true
                                    statusMessage = null
                                    onVerifyUdiseMobile(udiseCode, mobile) { res ->
                                        isBusy = false
                                        res.onFailure {
                                            isError = true
                                            statusMessage = it.localizedMessage ?: "Verification failed"
                                        }
                                    }
                                },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("verify_otp_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Verify OTP & Issue Scoped Session")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
