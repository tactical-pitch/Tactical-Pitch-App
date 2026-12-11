package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.Navy600
import com.example.ui.theme.Navy700
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy900
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary

@Composable
fun LegalPolicyDialog(onDismiss: () -> Unit) {
  var selectedTab by remember { mutableIntStateOf(0) }
  val tabs = listOf("Privacy", "Terms", "Deletion")

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = Navy800,
    titleContentColor = PureWhite,
    textContentColor = SkyBlueMuted,
    icon = {
      Icon(
        imageVector = Icons.Filled.Policy,
        contentDescription = null,
        tint = SkyBluePrimary,
        modifier = Modifier.size(28.dp),
      )
    },
    title = {
      Text(
        text = "Tactical Pitch Policies",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          tabs.forEachIndexed { index, label ->
            val selected = selectedTab == index
            FilterChip(
              selected = selected,
              onClick = { selectedTab = index },
              label = { Text(label) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = SkyBluePrimary,
                  selectedLabelColor = Navy950,
                  containerColor = Navy900,
                  labelColor = PureWhite,
                ),
              modifier = Modifier.weight(1f).testTag("legal_tab_$index"),
            )
          }
        }

        Surface(
          color = Navy900,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, Navy700),
          modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
        ) {
          Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            when (selectedTab) {
              0 -> {
                PolicyHeading("Data Collected")
                PolicyBody(
                  "Tactical Pitch uses Google Sign-In (User ID, display name, email) solely to authenticate your session and protect private Room PINs. Optional player names, jersey positions, ball coordinates, and coach arrows sync over HTTPS/TLS via Google Cloud Firestore."
                )
                PolicyHeading("Microphone & Squad Voice")
                PolicyBody(
                  "Audio is captured only when you grant RECORD_AUDIO permission and switch Mic: ON. Short voice packets are streamed live only to members of your current Room PIN and are never permanently recorded, sold, or used for ads."
                )
                PolicyHeading("Schools, Coaches & Minors")
                PolicyBody(
                  "No ads or behavioral tracking exist in this app. Coaches, schools, and parents/guardians authorize minor accounts joining private team rooms. Contact: nepgen.jaco@gmail.com."
                )
              }
              1 -> {
                PolicyHeading("Coaching & Safety Disclaimer")
                PolicyBody(
                  "Tactical Pitch is a visual walkthrough and voice whiteboard only—not medical or physical coaching clearance. Rugby carries physical risk; coaches and schools remain solely responsible for on-field supervision and player safety."
                )
                PolicyHeading("PIN Privacy & Liability")
                PolicyBody(
                  "Keep school/team PINs and Coach Passcodes private. The app is provided 'AS IS' without warranty, and the developer is not liable for indirect damages, field injuries, or third-party network outages."
                )
              }
              else -> {
                PolicyHeading("Instant Account Deletion")
                PolicyBody(
                  "Signed-in users can permanently delete their account and associated room/player data at any time from the Lobby using the Delete Account button."
                )
                PolicyHeading("Support Email Request")
                PolicyBody(
                  "If you uninstalled the app, email nepgen.jaco@gmail.com from your Google Sign-In address with subject 'Tactical Pitch Account Deletion Request' for deletion within 7 business days."
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("legal_dialog_close_button"),
      ) {
        Text("Close", color = SkyBluePrimary)
      }
    },
  )
}

@Composable
fun DeleteAccountConfirmDialog(
  isDeleting: Boolean,
  errorMessage: String?,
  onConfirmDelete: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = { if (!isDeleting) onDismiss() },
    containerColor = Navy800,
    titleContentColor = PureWhite,
    textContentColor = SkyBlueMuted,
    icon = {
      Icon(
        imageVector = Icons.Filled.DeleteForever,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(28.dp),
      )
    },
    title = {
      Text(
        text = stringResource(R.string.delete_account_title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = stringResource(R.string.delete_account_body),
          style = MaterialTheme.typography.bodyMedium,
          color = PureWhite,
        )
        if (!errorMessage.isNullOrBlank()) {
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onConfirmDelete,
        enabled = !isDeleting,
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = PureWhite,
          ),
        modifier = Modifier.height(48.dp).testTag("confirm_delete_account_button"),
      ) {
        if (isDeleting) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = PureWhite,
            strokeWidth = 2.dp,
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("Deleting...")
        } else {
          Text(stringResource(R.string.delete_account_confirm))
        }
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        enabled = !isDeleting,
        modifier = Modifier.height(48.dp).testTag("cancel_delete_account_button"),
      ) {
        Text("Cancel", color = SkyBluePrimary)
      }
    },
  )
}

@Composable
private fun PolicyHeading(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelLarge,
    color = SkyBluePrimary,
    fontWeight = FontWeight.Bold,
  )
}

@Composable
private fun PolicyBody(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.bodySmall,
    color = PureWhite,
  )
}
