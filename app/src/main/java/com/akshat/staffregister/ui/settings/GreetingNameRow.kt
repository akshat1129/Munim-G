package com.akshat.staffregister.ui.settings

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.ui.common.rememberContainer

/** "Greeting name" row for Settings: the name shown in the entrance greeting (optional). */
@Composable
fun GreetingNameRow() {
    val settings = rememberContainer().greetingSettings
    val name by settings.name.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { editing = true },
        headlineContent = { Text("Greeting name") },
        supportingContent = { Text(name.ifBlank { "Not set" }) }
    )

    if (editing) {
        var text by rememberSaveable { mutableStateOf(name) }
        LedgerAlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Greeting name") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Name (optional)") }
                )
            },
            confirmButton = {
                TextButton(onClick = { settings.setName(text); editing = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }
}
