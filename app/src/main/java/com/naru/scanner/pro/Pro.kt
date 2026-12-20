package com.naru.scanner.pro

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.naru.scanner.BuildConfig

/**
 * حالة Naru Scanner Pro.
 * الشراء بيتأكد من Google Play، وبنحفظ آخر حالة عشان التطبيق يشتغل من غير نت.
 */
object Pro {
    private var sp: SharedPreferences? = null
    private val owned = mutableStateOf(false)
    private val test = mutableStateOf(false)

    /** نسخة GitHub فيها زرار تجربة Pro. نسخة المتجر لأ. */
    val canTest: Boolean get() = BuildConfig.TEST_UNLOCK

    val active: Boolean get() = owned.value || test.value

    var testMode: Boolean
        get() = test.value
        set(v) {
            if (!canTest) return
            test.value = v
            sp?.edit()?.putBoolean("pro_test", v)?.apply()
        }

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("naru_pro", Context.MODE_PRIVATE)
        sp = p
        owned.value = p.getBoolean("pro_owned", false)
        test.value = canTest && p.getBoolean("pro_test", false)
        Billing.start(ctx.applicationContext)
    }

    internal fun setOwned(v: Boolean) {
        owned.value = v
        sp?.edit()?.putBoolean("pro_owned", v)?.apply()
    }
}

enum class Plan(val productId: String, val subscription: Boolean) {
    YEARLY("naru_pro_yearly", true),
    MONTHLY("naru_pro_monthly", true),
    LIFETIME("naru_pro_forever", false),
}

/** Google Play Billing. لو التطبيق مش متنزّل من المتجر، الشراء بيبقى مش متاح (مفيش كراش). */
object Billing : PurchasesUpdatedListener {
    private var client: BillingClient? = null
    val products = mutableStateMapOf<String, ProductDetails>()
    var ready by mutableStateOf(false)
        private set
    var unavailable by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    private val ours = Plan.entries.map { it.productId }.toSet()

    fun start(ctx: Context) {
        if (client != null) return
        val c = runCatching {
            BillingClient.newBuilder(ctx)
                .setListener(this)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                // Billing 8: بيرجع يتصل لوحده لو خدمة جوجل بلاي اتقفلت
                .enableAutoServiceReconnection()
                .build()
        }.getOrNull() ?: run { unavailable = true; return }
        client = c
        connect()
    }

    private fun connect() {
        val c = client ?: return
        runCatching {
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        ready = true
                        unavailable = false
                        queryProducts()
                        refresh()
                    } else {
                        unavailable = true
                    }
                }

                override fun onBillingServiceDisconnected() {
                    ready = false
                }
            })
        }.onFailure { unavailable = true }
    }

    /** بيجيب الأسعار من جوجل بلاي (عند الاتصال، وكل ما صفحة Pro تتفتح). */
    fun queryProducts() {
        val c = client?.takeIf { ready } ?: return
        val subs = QueryProductDetailsParams.newBuilder().setProductList(
            Plan.entries.filter { it.subscription }.map {
                QueryProductDetailsParams.Product.newBuilder().setProductId(it.productId).setProductType(BillingClient.ProductType.SUBS).build()
            },
        ).build()
        c.queryProductDetailsAsync(subs) { r, result ->
            if (r.responseCode == BillingClient.BillingResponseCode.OK) result.productDetailsList.forEach { products[it.productId] = it }
        }
        val inapp = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(Plan.LIFETIME.productId).setProductType(BillingClient.ProductType.INAPP).build()),
        ).build()
        c.queryProductDetailsAsync(inapp) { r, result ->
            if (r.responseCode == BillingClient.BillingResponseCode.OK) result.productDetailsList.forEach { products[it.productId] = it }
        }
    }

    /** بيراجع المشتريات (عند الفتح، وزرار "استرجاع المشتريات"). */
    fun refresh(onDone: ((Boolean) -> Unit)? = null) {
        val c = client
        if (c == null || !ready) {
            if (client != null && !ready) connect()
            onDone?.invoke(Pro.active)
            return
        }
        c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { r1, subs ->
            c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { r2, inapp ->
                if (r1.responseCode == BillingClient.BillingResponseCode.OK && r2.responseCode == BillingClient.BillingResponseCode.OK) {
                    Pro.setOwned(handle(subs + inapp))
                }
                onDone?.invoke(Pro.active)
            }
        }
    }

    /** بيأكد المشتريات الجديدة (لازم خلال 3 أيام وإلا جوجل بترجّع الفلوس). */
    private fun handle(list: List<Purchase>): Boolean {
        var any = false
        for (p in list) {
            if (p.products.none { it in ours }) continue
            if (p.purchaseState != Purchase.PurchaseState.PURCHASED) continue
            any = true
            if (!p.isAcknowledged) {
                client?.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
            }
        }
        return any
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        busy = false
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            if (handle(purchases)) Pro.setOwned(true)
        } else if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            refresh()
        }
    }

    private fun offer(pd: ProductDetails): ProductDetails.SubscriptionOfferDetails? {
        val offers = pd.subscriptionOfferDetails ?: return null
        // الخطة الأساسية (من غير عروض) أو أول عرض متاح
        return offers.firstOrNull { it.offerId == null } ?: offers.firstOrNull()
    }

    fun price(plan: Plan): String? {
        val pd = products[plan.productId] ?: return null
        return if (plan.subscription) offer(pd)?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
        else pd.oneTimePurchaseOfferDetails?.formattedPrice
    }

    /** سعر بالميكرو (للحساب "وفّر كام %"). */
    fun micros(plan: Plan): Long? {
        val pd = products[plan.productId] ?: return null
        return if (plan.subscription) offer(pd)?.pricingPhases?.pricingPhaseList?.lastOrNull()?.priceAmountMicros
        else pd.oneTimePurchaseOfferDetails?.priceAmountMicros
    }

    fun buy(activity: Activity, plan: Plan): Boolean {
        val c = client ?: return false
        val pd = products[plan.productId] ?: return false
        val b = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd)
        if (plan.subscription) b.setOfferToken(offer(pd)?.offerToken ?: return false)
        val r = c.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(b.build())).build())
        busy = r.responseCode == BillingClient.BillingResponseCode.OK
        return busy
    }
}
