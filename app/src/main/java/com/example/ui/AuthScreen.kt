package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.testTag
import com.example.auth.GoogleSignInButton
import com.example.auth.attemptAutoSignIn
import com.example.ui.components.LegalPolicyDialog
import com.example.ui.theme.Navy700
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy900
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary

@Composable
fun AuthScreen(onAuthSuccess: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { runCatching { CredentialManager.create(context) }.getOrNull() }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var isSigningIn by remember { mutableStateOf(false) }
  var autoSignInJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
  var showLegalDialog by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    autoSignInJob =
      attemptAutoSignIn(
        context = context,
        credentialManager = credentialManager,
        onAuthSuccess = onAuthSuccess,
        onUnauthenticated = {},
        scope = scope,
      )
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(Navy950, Navy900, Navy800)
          )
        )
        .safeDrawingPadding()
        .padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    // Decorative Tactical Pitch Lines (Top-to-Bottom)
    Canvas(modifier = Modifier.fillMaxSize()) {
      val lineColor = SkyBlueLight.copy(alpha = 0.09f)
      val stroke = 2.dp.toPx()
      val dashed = PathEffect.dashPathEffect(floatArrayOf(14f, 14f), 0f)
      drawLine(
        color = lineColor,
        start = Offset(0f, size.height * 0.5f),
        end = Offset(size.width, size.height * 0.5f),
        strokeWidth = stroke,
      )
      drawCircle(
        color = lineColor,
        radius = size.minDimension * 0.22f,
        center = Offset(size.width * 0.5f, size.height * 0.5f),
        style = Stroke(width = stroke, pathEffect = dashed),
      )
      drawLine(
        color = lineColor,
        start = Offset(0f, size.height * 0.22f),
        end = Offset(size.width, size.height * 0.22f),
        strokeWidth = stroke,
        pathEffect = dashed,
      )
      drawLine(
        color = lineColor,
        start = Offset(0f, size.height * 0.78f),
        end = Offset(size.width, size.height * 0.78f),
        strokeWidth = stroke,
        pathEffect = dashed,
      )
    }

    Card(
      modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
      shape = RoundedCornerShape(20.dp),
      border = BorderStroke(1.dp, Navy700),
      colors = CardDefaults.cardColors(containerColor = Navy800.copy(alpha = 0.96f)),
      elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Image(
          painter = painterResource(id = R.drawable.app_icon_emblem),
          contentDescription = stringResource(R.string.app_name),
          modifier = Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)),
        )

        Text(
          text = stringResource(R.string.auth_headline),
          style = MaterialTheme.typography.displaySmall,
          color = PureWhite,
        )

        Text(
          text = stringResource(R.string.subtitle_walkthrough),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        Text(
          text = stringResource(R.string.auth_description),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(6.dp))

        GoogleSignInButton(
          onBeforeSignIn = {
            autoSignInJob?.cancel()
            autoSignInJob = null
            errorMessage = null
          },
          onAuthSuccess = {
            errorMessage = null
            onAuthSuccess()
          },
          onAuthError = { msg -> errorMessage = msg },
          onAuthCancelled = {
            errorMessage = context.getString(R.string.auth_cancelled_hint)
          },
          onLoadingChanged = { loading -> isSigningIn = loading },
        )

        if (isSigningIn) {
          Text(
            text = stringResource(R.string.auth_opening_google),
            style = MaterialTheme.typography.bodyMedium,
            color = SkyBlueLight,
            textAlign = TextAlign.Center,
          )
        }

        val currentError = errorMessage
        if (currentError != null) {
          Text(
            text = currentError,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
          )
        }

        TextButton(
          onClick = { showLegalDialog = true },
          modifier = Modifier.height(48.dp).testTag("auth_privacy_terms_button"),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Filled.Policy,
              contentDescription = null,
              tint = SkyBlueLight,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = stringResource(R.string.privacy_and_terms),
              style = MaterialTheme.typography.labelLarge,
              color = SkyBlueLight,
            )
          }
        }
      }
    }

    if (showLegalDialog) {
      LegalPolicyDialog(onDismiss = { showLegalDialog = false })
    }
  }
}
