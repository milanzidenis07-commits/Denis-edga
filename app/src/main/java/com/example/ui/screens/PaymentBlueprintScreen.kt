package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.PaymentConstants
import com.example.data.PaymentGatewayClient
import com.example.ui.theme.AirtelRed
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.TigoBlue
import com.example.ui.theme.VerifiedGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentBlueprintScreen(
    controlNumber: String,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val apiConnected = PaymentGatewayClient.isConfigured()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Mchoro wa Mfumo wa Malipo",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Lipa Namba & Control Number API Blueprint",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("blueprint_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Rudi"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header status card
                Card(
                    colors = CardDefaults.cardColors(containerColor = EmeraldDeep),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "DENIS Daraja • TZS 500",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (apiConnected) VerifiedGreen else GoldAmber
                            ) {
                                Text(
                                    text = if (apiConnected) "API Live" else "Hybrid Queue",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = "Mpangilio wa kiufundi unaounganisha Airtel Lipa Namba ${PaymentConstants.AIRTEL_LIPA_NUMBER}, Tigo Lipa Namba ${PaymentConstants.TIGO_LIPA_NUMBER}, na Control Number za mitandao yote na Firestore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

                // Merchant endpoints card
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Namba za Kupokelea Malipo (${PaymentConstants.MERCHANT_NAME})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NetworkChip(
                                title = "Airtel Lipa Namba",
                                code = PaymentConstants.AIRTEL_LIPA_NUMBER,
                                accent = AirtelRed,
                                modifier = Modifier.weight(1f)
                            )
                            NetworkChip(
                                title = "Tigo Lipa Namba",
                                code = PaymentConstants.TIGO_LIPA_NUMBER,
                                accent = TigoBlue,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Control Number (Mitandao Yote)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = controlNumber,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // 5 Blueprint Steps
                BlueprintNode(
                    step = "1",
                    icon = Icons.Rounded.QrCode2,
                    title = "Kuzalisha Control Number (POST /create-control-number)",
                    detail = "Mtumiaji akiingia kwa Google Sign-In, app inatengeneza Control Number ya kipekee ($controlNumber) ya TZS 500 pamoja na Airtel ${PaymentConstants.AIRTEL_LIPA_NUMBER} na Tigo ${PaymentConstants.TIGO_LIPA_NUMBER} (Jina: ${PaymentConstants.MERCHANT_NAME})."
                )
                BlueprintNode(
                    step = "2",
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = "Malipo Kutoka Mtandao Wowote",
                    detail = "Mwanachama analipa TZS 500 kupitia Airtel Money, Tigo Pesa (Mixx by Yas), M-Pesa, Halopesa au Benki kwa kutumia Control Number au Lipa Namba."
                )
                BlueprintNode(
                    step = "3",
                    icon = Icons.Rounded.Api,
                    title = "Webhook & Polling API (GET /status/{controlNumber})",
                    detail = "Aggregator / Lipa Namba API inapokea malipo, inahakiki TZS 500 na mpokeaji DENIS Daraja, kisha inatuma webhook ya uthibitisho au app inakagua kupitia /v1/payments/status."
                )
                BlueprintNode(
                    step = "4",
                    icon = Icons.Rounded.Verified,
                    title = "Kutoa Join Code Kiotomatiki (status: code_ready)",
                    detail = "Mara tu malipo yanapothibitishwa, mfumo unatengeneza Join Code ya kipekee (mf. LUDT-A9F2C1) na kuiweka kwenye memberships/{uid} ili itokee moja kwa moja kwenye skrini ya mtumiaji."
                )
                BlueprintNode(
                    step = "5",
                    icon = Icons.Rounded.LockOpen,
                    title = "Kuingia Group Papo Hapo (status: active)",
                    detail = "Mtumiaji anabofya 'Tumia Join Code & Ingia Group', Firestore rules zinathibitisha Join Code yake, na vyumba vyote vya majadiliano vinafunguka."
                )

                // API JSON Contract card
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = VerifiedGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Muundo wa API Payload (JSON)",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = """
GET /v1/payments/status/$controlNumber
Response (200 OK):
{
  "paid": true,
  "amountTzs": 500,
  "merchantName": "DENIS Daraja",
  "joinCode": "LUDT-A9F2C1",
  "status": "code_ready"
}
                                """.trimIndent(),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkChip(
    title: String,
    code: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = accent.copy(alpha = 0.1f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = code,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun BlueprintNode(
    step: String,
    icon: ImageVector,
    title: String,
    detail: String
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Hatua $step • $title",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
