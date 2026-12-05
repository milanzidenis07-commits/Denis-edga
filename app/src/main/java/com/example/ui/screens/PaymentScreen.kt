package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Membership
import com.example.data.PaymentChannel
import com.example.data.PaymentConstants
import com.example.data.PaymentRequest
import com.example.data.UiState
import com.example.ui.theme.AirtelRed
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.PendingAmber
import com.example.ui.theme.TigoBlue
import com.example.ui.theme.VerifiedGreen

@Composable
fun PaymentScreen(
    membershipState: UiState<Membership?>,
    userPaymentsState: UiState<List<PaymentRequest>>,
    fallbackControlNumber: String,
    isAdmin: Boolean,
    isSubmitting: Boolean,
    onSubmitPayment: (phone: String, channel: PaymentChannel, ref: String, controlNo: String) -> Unit,
    onRegenerateControlNumber: () -> Unit,
    onCheckControlStatus: (controlNo: String) -> Unit,
    onRedeemJoinCode: (code: String) -> Unit,
    onOpenBlueprint: () -> Unit,
    onGoToTopics: () -> Unit,
    onCopiedToast: (String) -> Unit
) {
    val context = LocalContext.current
    val membership = (membershipState as? UiState.Success)?.data
    val controlNumber = membership?.controlNumber?.takeIf { it.isNotBlank() } ?: fallbackControlNumber
    val hasAccess = isAdmin || (membership?.hasActiveAccess == true)
    val isCodeReady = membership?.isCodeReady == true
    val issuedCode = membership?.joinCode.orEmpty()
    val status = membership?.status ?: "unpaid"

    var selectedChannel by remember { mutableStateOf(PaymentChannel.CONTROL_NUMBER) }
    var phoneInput by remember { mutableStateOf("") }
    var refInput by remember { mutableStateOf("") }
    var joinCodeInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(issuedCode) {
        if (issuedCode.isNotBlank() && joinCodeInput.isBlank()) {
            joinCodeInput = issuedCode
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero VIP Membership Pass & Control Number Card
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = EmeraldDeep),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_vip_pass),
                            contentDescription = "Alama ya Uanachama",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .border(2.dp, GoldBright, CircleShape)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kadi ya Uanachama • TZS 500",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val badgeColor = when {
                                hasAccess -> VerifiedGreen
                                isCodeReady -> Color(0xFF0E7C6B)
                                status == "pending" -> PendingAmber
                                else -> Color(0xFF8C2D19)
                            }
                            val badgeLabel = when {
                                isAdmin -> "Admin • Access Kamili"
                                hasAccess -> "Imelipiwa • Access Iko Wazi"
                                isCodeReady -> "Join Code Imetolewa ✓"
                                status == "pending" -> "Inasubiri Uthibitisho"
                                else -> "Haijalipiwa • Lipa TZS 500"
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = badgeColor
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = when {
                                            hasAccess -> Icons.Rounded.CheckCircle
                                            isCodeReady -> Icons.Rounded.Key
                                            status == "pending" -> Icons.Rounded.HourglassTop
                                            else -> Icons.Rounded.Lock
                                        },
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = badgeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "CONTROL NUMBER YAKO (MITANDAO YOTE)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GoldBright
                                    )
                                    Text(
                                        text = controlNumber,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyToClipboard(context, "Control Number", controlNumber)
                                        onCopiedToast("Control Number $controlNumber imenakiliwa!")
                                    },
                                    modifier = Modifier.testTag("copy_control_number_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Nakili Control Number",
                                        tint = Color.White
                                    )
                                }
                            }
                            if (!hasAccess && !isCodeReady) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TextButton(
                                        onClick = onRegenerateControlNumber,
                                        enabled = !isSubmitting,
                                        modifier = Modifier.testTag("regenerate_control_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = GoldBright,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Tengeneza Mpya",
                                            color = GoldBright,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    TextButton(
                                        onClick = { onCheckControlStatus(controlNumber) },
                                        enabled = !isSubmitting,
                                        modifier = Modifier.testTag("check_control_status_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Sync,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Kagua Malipo",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenBlueprint,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_blueprint_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountTree,
                                contentDescription = null,
                                tint = GoldBright,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Mchoro wa API",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (hasAccess) {
                            Button(
                                onClick = onGoToTopics,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Nenda Kwenye Mada",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }

            // Automatic Join Code Card (Appears prominently when payment is verified -> code_ready)
            if (isCodeReady) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = VerifiedGreen.copy(alpha = 0.12f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, VerifiedGreen, MaterialTheme.shapes.large)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = VerifiedGreen
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Hongera! Join Code Yako Imefika",
                                style = MaterialTheme.typography.titleMedium,
                                color = VerifiedGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Malipo yako ya TZS 500 yamethibitishwa. Tumia Join Code hii kuingia kwenye group la majadiliano:",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = issuedCode,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = VerifiedGreen
                                )
                                IconButton(
                                    onClick = {
                                        copyToClipboard(context, "Join Code", issuedCode)
                                        onCopiedToast("Join Code $issuedCode imenakiliwa!")
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Nakili Join Code",
                                        tint = VerifiedGreen
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = joinCodeInput,
                            onValueChange = { joinCodeInput = it },
                            label = { Text("Join Code ya Group") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("join_code_input")
                        )
                        Button(
                            onClick = { onRedeemJoinCode(joinCodeInput) },
                            enabled = !isSubmitting && joinCodeInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("redeem_join_code_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isSubmitting) "Inafungua..." else "Tumia Join Code & Ingia Group")
                        }
                    }
                }
            }

            // Quick Copy Lipa Namba & Control Number Cards
            Text(
                text = "Chagua Njia ya Kulipia TZS 500 (${PaymentConstants.MERCHANT_NAME})",
                style = MaterialTheme.typography.titleMedium
            )

            LipaNambaCard(
                channel = PaymentChannel.CONTROL_NUMBER,
                numberText = controlNumber,
                brandColor = EmeraldDeep,
                isSelected = selectedChannel == PaymentChannel.CONTROL_NUMBER,
                copyTestTag = "copy_control_channel",
                onSelect = { selectedChannel = PaymentChannel.CONTROL_NUMBER },
                onCopy = {
                    copyToClipboard(context, "Control Number", controlNumber)
                    onCopiedToast("Control Number $controlNumber imenakiliwa!")
                }
            )

            LipaNambaCard(
                channel = PaymentChannel.AIRTEL_LIPA,
                numberText = PaymentConstants.AIRTEL_LIPA_NUMBER,
                brandColor = AirtelRed,
                isSelected = selectedChannel == PaymentChannel.AIRTEL_LIPA,
                copyTestTag = "copy_airtel_lipa",
                onSelect = { selectedChannel = PaymentChannel.AIRTEL_LIPA },
                onCopy = {
                    copyToClipboard(context, "Airtel Lipa Namba", PaymentConstants.AIRTEL_LIPA_NUMBER)
                    onCopiedToast("Airtel Lipa Namba ${PaymentConstants.AIRTEL_LIPA_NUMBER} imenakiliwa!")
                }
            )

            LipaNambaCard(
                channel = PaymentChannel.TIGO_LIPA,
                numberText = PaymentConstants.TIGO_LIPA_NUMBER,
                brandColor = TigoBlue,
                isSelected = selectedChannel == PaymentChannel.TIGO_LIPA,
                copyTestTag = "copy_tigo_lipa",
                onSelect = { selectedChannel = PaymentChannel.TIGO_LIPA },
                onCopy = {
                    copyToClipboard(context, "Tigo Lipa Namba", PaymentConstants.TIGO_LIPA_NUMBER)
                    onCopiedToast("Tigo Lipa Namba ${PaymentConstants.TIGO_LIPA_NUMBER} imenakiliwa!")
                }
            )

            // Payment Verification Submission Card
            if (!hasAccess && !isCodeReady) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Wasilisha Malipo Ili Upate Join Code",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Baada ya kulipa TZS 500 kwa Control Number ($controlNumber) au Lipa Namba (${PaymentConstants.MERCHANT_NAME}), jaza muamala wako. Join Code yako itatokea hapa kiotomatiki baada ya uthibitisho.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it; localError = null },
                            label = { Text("Namba ya Simu Uliyolipa (mf. 0784123456)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("payment_phone_input")
                        )

                        OutlinedTextField(
                            value = refInput,
                            onValueChange = { refInput = it; localError = null },
                            label = { Text("Namba ya Muamala / Reference (mf. PP261204...)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("payment_ref_input")
                        )

                        if (localError != null) {
                            Text(
                                text = localError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Button(
                            onClick = {
                                val p = phoneInput.trim()
                                val r = refInput.trim()
                                if (p.length < 6 || p.length > 20) {
                                    localError = "Weka namba sahihi ya simu (tarakimu 6–20)."
                                } else if (r.length < 4) {
                                    localError = "Weka namba sahihi ya muamala (angalau herufi 4)."
                                } else {
                                    onSubmitPayment(p, selectedChannel, r, controlNumber)
                                    refInput = ""
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("submit_payment_button")
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Inatuma...")
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Tuma Uthibitisho wa TZS 500")
                            }
                        }
                    }
                }
            }

            // Payment History
            val payments = (userPaymentsState as? UiState.Success)?.data.orEmpty()
            if (payments.isNotEmpty()) {
                Text(
                    text = "Historia ya Maombi Yako",
                    style = MaterialTheme.typography.titleMedium
                )
                payments.forEach { req ->
                    PaymentHistoryItem(req)
                }
            }
        }
    }
}

@Composable
private fun LipaNambaCard(
    channel: PaymentChannel,
    numberText: String,
    brandColor: Color,
    isSelected: Boolean,
    copyTestTag: String,
    onSelect: () -> Unit,
    onCopy: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                brandColor.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) brandColor else MaterialTheme.colorScheme.outline,
                shape = MaterialTheme.shapes.medium
            )
            .clickable(onClick = onSelect)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onSelect
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.labelSw,
                    style = MaterialTheme.typography.titleSmall,
                    color = brandColor,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$numberText • ${PaymentConstants.MERCHANT_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = channel.subtitleSw,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.testTag(copyTestTag)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Nakili ${channel.labelSw}",
                    tint = brandColor
                )
            }
        }
    }
}

@Composable
private fun PaymentHistoryItem(req: PaymentRequest) {
    val statusColor = when (req.status) {
        "verified" -> VerifiedGreen
        "rejected" -> MaterialTheme.colorScheme.error
        else -> PendingAmber
    }
    val statusText = when (req.status) {
        "verified" -> "Imethibitishwa"
        "rejected" -> "Imekataliwa"
        else -> "Inasubiri"
    }
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${PaymentChannel.fromWire(req.channel).labelSw} (${req.lipaOrControlTarget})",
                    style = MaterialTheme.typography.titleSmall
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = "Muamala: ${req.transactionRef} • Simu: ${req.phoneNumber} • TZS ${req.amountTzs}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (req.reviewerNote.isNotBlank()) {
                Text(
                    text = req.reviewerNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}
