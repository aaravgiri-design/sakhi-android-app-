package com.sakhi.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sakhi.app.data.Contact
import com.sakhi.app.ui.UiState
import com.sakhi.app.ui.components.MutedNote
import com.sakhi.app.ui.components.PrimaryButton
import com.sakhi.app.ui.components.SakhiCard
import com.sakhi.app.ui.components.SectionLabel
import com.sakhi.app.ui.components.TextAction
import com.sakhi.app.ui.theme.SakhiCrimson
import com.sakhi.app.ui.theme.SakhiOutline
import com.sakhi.app.ui.theme.SakhiSurface
import com.sakhi.app.ui.theme.SakhiSurfaceHigh
import com.sakhi.app.ui.theme.SakhiTeal
import com.sakhi.app.ui.theme.SakhiTextPrimary
import com.sakhi.app.ui.theme.SakhiTextSecondary

@Composable
fun ContactsScreen(
    state: UiState,
    onAdd: (String, String, String?, Boolean) -> Unit,
    onUpdate: (Contact) -> Unit,
    onDelete: (Contact) -> Unit,
    onToggleReceivesSos: (Contact) -> Unit,
) {
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Contact?>(null) }
    var deleting by remember { mutableStateOf<Contact?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Emergency contacts",
            style = MaterialTheme.typography.headlineMedium,
            color = SakhiTextPrimary,
        )
        MutedNote(
            "${state.contactCount} of ${state.contactLimit} contacts. " +
                "Tap the checkbox to include someone in the SOS location message.",
        )

        PrimaryButton(
            text = "Add contact",
            onClick = {
                editing = null
                showEditor = true
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = state.contactCount < state.contactLimit,
        )

        if (state.contactCount >= state.contactLimit) {
            MutedNote("V1 supports up to ${state.contactLimit} contacts. Remove one to add another.")
        }

        if (state.contacts.isEmpty()) {
            SakhiCard {
                Text(
                    text = "No contacts yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = SakhiTextPrimary,
                )
                MutedNote(
                    "Add someone you trust. SAKHI only prepares a message for you to review and send; " +
                        "it never contacts anyone on its own.",
                )
            }
        }

        state.contacts.forEach { contact ->
            ContactCard(
                contact = contact,
                onToggle = { onToggleReceivesSos(contact) },
                onEdit = {
                    editing = contact
                    showEditor = true
                },
                onDelete = { deleting = contact },
            )
        }

        MutedNote(
            "Phone numbers are stored only on this phone. SAKHI has no server and no accounts in V1.",
        )
    }

    if (showEditor) {
        ContactEditorDialog(
            initial = editing,
            onDismiss = { showEditor = false },
            onSave = { name, phone, relationship, receivesSos ->
                val target = editing
                if (target == null) {
                    onAdd(name, phone, relationship, receivesSos)
                } else {
                    onUpdate(
                        target.copy(
                            name = name.trim(),
                            phone = phone.trim(),
                            relationship = relationship?.trim()?.takeIf { it.isNotEmpty() },
                            receivesSos = receivesSos,
                        ),
                    )
                }
                showEditor = false
            },
        )
    }

    deleting?.let { contact ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = SakhiSurface,
            title = { Text("Delete contact?") },
            text = { Text("Remove ${contact.name} from your emergency contacts? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    onDelete(contact)
                }) {
                    Text("Delete", color = SakhiCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ContactCard(
    contact: Contact,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    SakhiCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = contact.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = SakhiTextPrimary,
                )
                contact.relationship?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = SakhiTeal,
                    )
                }
                Text(
                    text = contact.phone,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SakhiTextSecondary,
                )
            }
            TextAction("Edit", onClick = onEdit)
            TextAction("Delete", onClick = onDelete, color = SakhiCrimson)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SakhiSurfaceHigh,
            border = BorderStroke(1.dp, SakhiOutline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = contact.receivesSos, onCheckedChange = { onToggle() })
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Receives SOS location messages",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SakhiTextPrimary,
                    )
                    if (contact.receivesSos) {
                        Text(
                            text = "Included when you prepare a location message",
                            style = MaterialTheme.typography.bodySmall,
                            color = SakhiTextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactEditorDialog(
    initial: Contact?,
    onDismiss: () -> Unit,
    onSave: (String, String, String?, Boolean) -> Unit,
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var phone by remember(initial?.id) { mutableStateOf(initial?.phone.orEmpty()) }
    var relationship by remember(initial?.id) { mutableStateOf(initial?.relationship.orEmpty()) }
    var receivesSos by remember(initial?.id) { mutableStateOf(initial?.receivesSos ?: false) }

    val canSave = name.isNotBlank() && phone.count { it.isDigit() } >= 3

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SakhiSurface,
        title = {
            Text(if (initial == null) "Add contact" else "Edit contact")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = relationship,
                    onValueChange = { relationship = it },
                    label = { Text("Relationship (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = receivesSos, onCheckedChange = { receivesSos = it })
                    Column(
                        Modifier
                            .padding(start = 10.dp)
                            .weight(1f),
                    ) {
                        Text(
                            text = "Receives SOS location messages",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SakhiTextPrimary,
                        )
                        Text(
                            text = "You still press Send in your messaging app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SakhiTextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, phone, relationship, receivesSos) },
                enabled = canSave,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
