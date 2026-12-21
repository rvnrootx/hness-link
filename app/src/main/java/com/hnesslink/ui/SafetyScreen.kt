package com.hnesslink.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.HnessLinkApp
import com.hnesslink.crash.CrashPhase
import com.hnesslink.crash.SosSender
import java.util.Locale

/** Feature 4: crash detection switch, emergency contact and Test SOS. */
@Composable
fun SafetyScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { HnessLinkApp.from(context) }
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val crashState by app.crashDetector.state.collectAsStateWithLifecycle()

    var contactText by rememberSaveable { mutableStateOf(settings.emergencyContact) }
    var status by remember { mutableStateOf<String?>(null) }
    var hasSms by remember { mutableStateOf(hasPermission(context, Manifest.permission.SEND_SMS)) }
    var hasPhone by remember { mutableStateOf(hasPermission(context, Manifest.permission.CALL_PHONE)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasSms = hasPermission(context, Manifest.permission.SEND_SMS)
        hasPhone = hasPermission(context, Manifest.permission.CALL_PHONE)
        status = "SMS allowed: $hasSms. Phone allowed: $hasPhone."
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "crash-switch") {
            SafetyCard(title = "Crash detection and SOS") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Crash detection",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Watches for a hard hit (over 4 g) with a tip-over angle over 65 degrees. " +
                                "Runs while riding and for 5 minutes after the bike stops. Pauses below 20% phone battery.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.crashDetectionEnabled,
                        onCheckedChange = { enabled ->
                            app.settings.setCrashDetectionEnabled(enabled)
                            app.crashDetector.refreshSetting()
                        },
                    )
                }
                val phaseText = when {
                    crashState.phase == CrashPhase.COUNTDOWN -> "Countdown running"
                    crashState.monitoring -> "Monitoring"
                    else -> "Idle (not riding, off, or battery below 20%)"
                }
                Text(
                    text = "Status: $phaseText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "After a confirmed crash the app counts down 10 seconds. Tap I'm OK to cancel. " +
                        "After the countdown it sends an SMS with a map link, or calls the contact if the SMS fails.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "emergency-contact") {
            SafetyCard(title = "Emergency contact") {
                OutlinedTextField(
                    value = contactText,
                    onValueChange = { contactText = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val valid = SosSender.isValidPhoneNumber(contactText)
                if (contactText.isNotBlank() && !valid) {
                    Text(
                        text = "Enter 7 to 15 digits. Spaces, dashes and a leading + are OK.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = {
                        if (valid) {
                            app.settings.setEmergencyContact(contactText.trim())
                            status = "Emergency contact saved."
                        } else {
                            status = "Enter a valid phone number first."
                        }
                    },
                    enabled = valid,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save contact")
                }
                if (settings.emergencyContact.isNotBlank()) {
                    Text(
                        text = "Saved contact: ${settings.emergencyContact}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "sos-test") {
            SafetyCard(title = "SOS test and permissions") {
                if (!hasSms || !hasPhone) {
                    Button(
                        onClick = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Allow SMS and phone")
                    }
                } else {
                    Text(
                        text = "SMS and phone permissions are on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (!SosSender.isValidPhoneNumber(settings.emergencyContact)) {
                            status = "Save an emergency contact first."
                        } else {
                            status = "Test SOS started. Tap I'm OK to cancel."
                            app.crashDetector.testSos()
                        }
                    },
                    enabled = crashState.phase != CrashPhase.COUNTDOWN,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Test SOS")
                }
                Text(
                    text = "Test SOS runs the same 10 second countdown as a real crash. With a saved contact it sends a real SMS unless you cancel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                status?.let { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                crashState.message?.let { message ->
                    Text(
                        text = "Last event: $message",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                crashState.lastEvent?.let { event ->
                    Text(
                        text = "Peak ${String.format(Locale.US, "%.1f", event.peakG)} g | " +
                            "tilt ${String.format(Locale.US, "%.0f", event.tiltAngleDeg)}° | " +
                            "speed before ${String.format(Locale.US, "%.0f", event.speedBeforeKmh)} km/h | " +
                            "SMS ${if (event.sosSent) "yes" else "no"} | " +
                            "cancelled ${if (event.cancelled) "yes" else "no"}" +
                            if (event.test) " | test" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun SafetyCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}
