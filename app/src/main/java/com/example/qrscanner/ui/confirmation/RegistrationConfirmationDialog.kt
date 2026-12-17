package com.example.qrscanner.ui.confirmation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.qrscanner.domain.model.ExtractionConfidence
import com.example.qrscanner.viewmodel.ScannerStage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun RegistrationConfirmationDialog(
    state: ScannerStage.Confirmation,
    onFieldsChange: (firstName: String, lastName: String, dob: String) -> Unit,
    onManualCrop: () -> Unit,
    onConfirmSave: () -> Unit,
    onCancelRescan: () -> Unit,
) {
    val portraitImageBitmap = remember(state.extraction.croppedPortrait) {
        state.extraction.croppedPortrait.asImageBitmap()
    }

    Dialog(
        onDismissRequest = { if (!state.isSaving) onCancelRescan() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !state.isSaving,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 540.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.confirm_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.confirm_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Extracted Portrait + Confidence + Manual Crop trigger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        bitmap = portraitImageBitmap,
                        contentDescription = stringResource(R.string.field_photo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 104.dp, height = 132.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                1.5.dp,
                                MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(12.dp),
                            ),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ConfidenceBadge(confidence = state.extraction.confidence)

                        Text(
                            text = "${stringResource(R.string.field_identifier)}: ${state.parsedQrData.uniqueIdentifier}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OutlinedButton(
                            onClick = onManualCrop,
                            enabled = !state.isSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_crop_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Crop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_manual_crop),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                // Editable Extracted Data Fields
                OutlinedTextField(
                    value = state.firstName,
                    onValueChange = { onFieldsChange(it, state.lastName, state.dateOfBirth) },
                    label = { Text(stringResource(R.string.field_first_name)) },
                    singleLine = true,
                    isError = state.hasValidationError && state.firstName.isBlank(),
                    enabled = !state.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_first_name_input"),
                )

                OutlinedTextField(
                    value = state.lastName,
                    onValueChange = { onFieldsChange(state.firstName, it, state.dateOfBirth) },
                    label = { Text(stringResource(R.string.field_last_name)) },
                    singleLine = true,
                    isError = state.hasValidationError && state.lastName.isBlank(),
                    enabled = !state.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_last_name_input"),
                )

                OutlinedTextField(
                    value = state.dateOfBirth,
                    onValueChange = { onFieldsChange(state.firstName, state.lastName, it) },
                    label = { Text(stringResource(R.string.field_dob)) },
                    singleLine = true,
                    enabled = !state.isSaving,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = JetBrainsMonoFamily,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_dob_input"),
                )

                if (state.hasValidationError) {
                    Text(
                        text = stringResource(R.string.confirm_validation_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // Primary & Secondary Actions
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onConfirmSave,
                        enabled = !state.isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("confirm_save_button"),
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_confirm_save),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }

                    TextButton(
                        onClick = onCancelRescan,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cancel_rescan_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel_rescan),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfidenceBadge(confidence: ExtractionConfidence) {
    val (bg, fg, icon, textRes) = when (confidence) {
        ExtractionConfidence.HIGH -> Quad(
            StatusSuccess.copy(alpha = 0.14f),
            StatusSuccess,
            Icons.Default.CheckCircle,
            R.string.extraction_confidence_high,
        )
        ExtractionConfidence.MEDIUM -> Quad(
            StatusWarning.copy(alpha = 0.14f),
            StatusWarning,
            Icons.Default.Warning,
            R.string.extraction_confidence_medium,
        )
        ExtractionConfidence.LOW -> Quad(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            Icons.Default.Warning,
            R.string.extraction_confidence_low,
        )
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.labelMedium,
            color = fg,
        )
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
