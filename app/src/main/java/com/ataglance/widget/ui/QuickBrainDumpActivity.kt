package com.ataglance.widget.ui

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.data.tasks.GoogleTasksRepository
import com.ataglance.widget.ui.theme.AtAGlanceTheme
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class QuickBrainDumpActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = WidgetStateStore(applicationContext)
        val googleTasksRepo = GoogleTasksRepository(applicationContext)

        setContent {
            AtAGlanceTheme {
                QuickBrainDumpSheet(
                    onDismiss = { finish() },
                    onSubmit = { title, dueDateIso, isInboxDump, closeAfter ->
                        if (isInboxDump) {
                            store.addLocalTask(title = title, dueDateIso = "", isInboxDump = true)
                        } else {
                            val settings = store.getSettings()
                            val remoteCreated = googleTasksRepo.createRemoteTask(settings, title, dueDateIso)
                            if (remoteCreated != null) {
                                store.updateSnapshot { snap ->
                                    snap.copy(
                                        tasks = listOf(remoteCreated) + snap.tasks,
                                        lastUpdatedEpochMs = System.currentTimeMillis()
                                    )
                                }
                            } else {
                                store.addLocalTask(title = title, dueDateIso = dueDateIso, isInboxDump = false)
                            }
                        }
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                        if (closeAfter) finish()
                    }
                )
            }
        }
    }
}

@Composable
private fun QuickBrainDumpSheet(
    onDismiss: () -> Unit,
    onSubmit: suspend (String, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var text by remember { mutableStateOf("") }
    var selectedDue by remember { mutableStateOf("today") }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || saving) return
        saving = true
        val today = LocalDate.now()
        val dueIso = when (selectedDue) {
            "today" -> today.toString()
            "tomorrow" -> today.plusDays(1).toString()
            "overdue" -> today.minusDays(1).toString()
            else -> ""
        }
        scope.launch {
            onSubmit(trimmed, dueIso)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { onDismiss() }
            .imePadding()
            .navigationBarsPadding()
            .padding(12.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {},
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Quick Brain Dump",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    placeholder = { Text("Capture before it slips away...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() })
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedDue == "today",
                        onClick = { selectedDue = "today" },
                        label = { Text("Today") }
                    )
                    FilterChip(
                        selected = selectedDue == "tomorrow",
                        onClick = { selectedDue = "tomorrow" },
                        label = { Text("Tomorrow") }
                    )
                    FilterChip(
                        selected = selectedDue == "overdue",
                        onClick = { selectedDue = "overdue" },
                        label = { Text("Urgent") }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { submit() },
                    enabled = text.isNotBlank() && !saving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(if (saving) "Saving..." else "Add to Tasks & Update Widget")
                }
            }
        }
    }
}
