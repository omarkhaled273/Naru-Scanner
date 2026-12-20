package com.naru.scanner.ui.pro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pro.Billing
import com.naru.scanner.pro.Plan
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.LogoMark
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.util.toast
import kotlin.math.roundToInt

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun ProScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var plan by remember { mutableStateOf(Plan.YEARLY) }
    var restoring by remember { mutableStateOf(false) }
    val active = Pro.active
    LaunchedEffect(Unit) {
        Billing.queryProducts()
        Billing.refresh()
    }

    Scaffold(topBar = { NaruTopBar(title = "", onBack = { nav.popBackStack() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                LogoMark(84)
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFFC94D), Color(0xFFFF8A3D)))),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.WorkspacePremium, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
            Text(s.proTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Text(
                if (active) s.youArePro else s.proSub, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Feature(Icons.Outlined.AutoAwesome, s.proF1)
                Feature(Icons.Outlined.Block, s.proF2)
                Feature(Icons.Outlined.Draw, s.proF3)
                Feature(Icons.Outlined.Lock, s.proF4)
                Feature(Icons.Outlined.Collections, s.proF5)
            }
            Spacer(Modifier.height(18.dp))
            if (active && !Pro.testMode) {
                OwnedCard()
            } else {
                val monthly = Billing.micros(Plan.MONTHLY)
                val yearly = Billing.micros(Plan.YEARLY)
                val save = if (monthly != null && yearly != null && monthly > 0) (100 - yearly * 100.0 / (monthly * 12)).roundToInt() else 0
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("plans")) {
                    PlanCard(s.planYearly, Billing.price(Plan.YEARLY), s.perYear, plan == Plan.YEARLY, if (save > 0) s.savePct(save) else s.bestValue) { plan = Plan.YEARLY }
                    PlanCard(s.planMonthly, Billing.price(Plan.MONTHLY), s.perMonth, plan == Plan.MONTHLY, null) { plan = Plan.MONTHLY }
                    PlanCard(s.planLifetime, Billing.price(Plan.LIFETIME), s.oneTime, plan == Plan.LIFETIME, null) { plan = Plan.LIFETIME }
                }
                Spacer(Modifier.height(16.dp))
                val canBuy = Billing.ready && Billing.price(plan) != null
                Button(
                    onClick = {
                        val a = ctx.findActivity()
                        if (a == null || !Billing.buy(a, plan)) ctx.toast(s.billingUnavailable)
                    },
                    enabled = canBuy && !Billing.busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    if (Billing.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Text(if (plan == Plan.LIFETIME) s.buyOnce else s.subscribe, fontWeight = FontWeight.Bold)
                }
                if (!canBuy) {
                    Text(
                        if (Billing.ready) s.planUnavailable else s.billingUnavailable, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
                    )
                }
                TextButton(
                    onClick = {
                        restoring = true
                        Billing.refresh { ok ->
                            restoring = false
                            android.os.Handler(android.os.Looper.getMainLooper()).post { ctx.toast(if (ok) s.proActive else s.nothingToRestore) }
                        }
                    },
                    enabled = !restoring,
                ) { Text(s.restore) }
                if (plan != Plan.LIFETIME) {
                    Text(
                        s.autoRenew, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            TextButton(onClick = { nav.navigate(com.naru.scanner.ui.Routes.PRIVACY) }) {
                Text(s.privacyPolicy, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun OwnedCard() {
    val ctx = LocalContext.current
    val s = LocalStr.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(32.dp))
        Text(s.youArePro, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(top = 6.dp))
        TextButton(onClick = {
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions?package=${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }) { Text(s.manageSub) }
    }
}

@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp)) }
        HGap(12)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PlanCard(title: String, price: String?, per: String, selected: Boolean, tag: String?, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "pb")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainer)
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(20.dp))
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                .padding(4.dp).clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
        HGap(12)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold)
                if (tag != null) {
                    HGap(8)
                    Text(
                        tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFFF8A3D)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(per, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(price ?: "—", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}
