package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ConversationMessage
import com.example.model.MessageRole
import com.example.model.UiState
import com.example.ui.theme.LazCoralError
import com.example.ui.theme.LazCyanCore
import com.example.ui.theme.LazElectricBlue
import com.example.ui.theme.LazEmeraldActive
import com.example.ui.theme.LazNavyBorder
import com.example.ui.theme.LazNavyElevated
import com.example.ui.theme.LazNavySurface
import com.example.ui.theme.LazPurpleGlow
import com.example.ui.theme.LazTextPrimary
import com.example.ui.theme.LazTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    messagesState: UiState<List<ConversationMessage>>,
    onDeleteMessage: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val dateFormat = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Conversation History",
                        style = MaterialTheme.typography.headlineMedium,
                        color = LazTextPrimary
                    )
                    Text(
                        text = "Saved locally on your device",
                        style = MaterialTheme.typography.bodySmall,
                        color = LazTextSecondary
                    )
                }

                if (messagesState is UiState.Success && messagesState.data.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onRequestClearHistory,
                        border = BorderStroke(1.dp, LazCoralError.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("clear_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Clear all history",
                            tint = LazCoralError,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search messages or commands…", color = LazTextSecondary) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = LazCyanCore)
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LazCyanCore,
                    unfocusedBorderColor = LazNavyBorder,
                    focusedContainerColor = LazNavySurface,
                    unfocusedContainerColor = LazNavySurface,
                    focusedTextColor = LazTextPrimary,
                    unfocusedTextColor = LazTextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input")
            )

            when (messagesState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LazCyanCore)
                    }
                }
                is UiState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = LazCoralError.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LazCoralError.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = messagesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LazCoralError,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    val filtered = messagesState.data
                        .reversed()
                        .filter { msg ->
                            searchQuery.isBlank() ||
                                msg.content.contains(searchQuery, ignoreCase = true) ||
                                (msg.actionSummary?.contains(searchQuery, ignoreCase = true) == true)
                        }

                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Forum,
                                    contentDescription = null,
                                    tint = LazElectricBlue,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = if (searchQuery.isBlank()) "No conversations yet" else "No matching messages",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = LazTextPrimary
                                )
                                Text(
                                    text = "Talk to LAZ AI in English, Hindi, or Hinglish to start building your history.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LazTextSecondary
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id.ifBlank { it.hashCode().toString() } }) { msg ->
                                val isUser = msg.parsedRole == MessageRole.USER
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (isUser) LazNavyElevated else LazNavySurface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isUser) LazElectricBlue.copy(alpha = 0.45f) else LazNavyBorder
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isUser) "YOU" else "LAZ AI",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isUser) LazCyanCore else LazPurpleGlow
                                                )
                                                Text(
                                                    text = "${msg.parsedSource.name} • ${msg.parsedLanguage.shortLabel}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LazTextSecondary
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = msg.content,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = LazTextPrimary
                                            )
                                            if (!msg.actionSummary.isNullOrBlank()) {
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = "Executed: ${msg.actionSummary}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LazEmeraldActive
                                                )
                                            }
                                            if (msg.createdAtMillis > 0L) {
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = dateFormat.format(Date(msg.createdAtMillis)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LazTextSecondary
                                                )
                                            }
                                        }
                                        if (msg.id.isNotBlank()) {
                                            IconButton(
                                                onClick = { onDeleteMessage(msg.id) },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("delete_message_${msg.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Delete message",
                                                    tint = LazTextSecondary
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
