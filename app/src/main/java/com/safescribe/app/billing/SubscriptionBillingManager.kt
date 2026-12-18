package com.safescribe.app.billing

import android.app.Activity
import android.content.Context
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
import com.safescribe.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PurchaseOption(val id: String) {
    MONTHLY("monthly"),
    ANNUAL("annual"),
    LIFETIME("safescribe_pro_lifetime")
}

data class SubscriptionUiState(
    val isProSubscriber: Boolean = false,
    val isLifetimePro: Boolean = false,
    val debugOverrideActive: Boolean = false,
    val isStoreReady: Boolean = false,
    val isPurchasing: Boolean = false,
    val monthlyPrice: String = "6,99 €",
    val annualPrice: String = "39,99 €",
    val lifetimePrice: String = "69,99 €",
    val hasAnnualFreeTrial: Boolean = true,
    val freeSecondsUsedThisMonth: Long = 0L,
    val freeSecondsLimitPerMonth: Long = SubscriptionBillingManager.FREE_MONTHLY_SECONDS,
    val lastMessage: String? = null
) {
    val isPro: Boolean get() = isProSubscriber || isLifetimePro || debugOverrideActive

    val freeRemainingSeconds: Long
        get() = (freeSecondsLimitPerMonth - freeSecondsUsedThisMonth).coerceAtLeast(0L)

    val freeUsedMinutes: Int
        get() = (freeSecondsUsedThisMonth / 60L).toInt()

    val freeLimitMinutes: Int
        get() = (freeSecondsLimitPerMonth / 60L).toInt()
}

/**
 * Google Play Billing v8 manager for SafeScribe Pro:
 * - Subscription product (`SUBS`): `safescribe_pro`
 *   - Base plan `monthly` (6,99 EUR / month)
 *   - Base plan `annual` (39,99 EUR / year + 7-day free trial offer)
 * - One-time Lifetime unlock (`INAPP`): `safescribe_pro_lifetime` (69,99 EUR one-time)
 * - Zero ads, zero trackers, zero Demo unlock buttons in release builds.
 * - Verified entitlements are cached locally so Pro continues working 100% offline.
 */
class SubscriptionBillingManager(context: Context) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var cachedSubsDetails: ProductDetails? = null
    private var cachedLifetimeDetails: ProductDetails? = null
    private var monthlyOfferToken: String? = null
    private var annualOfferToken: String? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<SubscriptionUiState> = _state.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    private fun loadInitialState(): SubscriptionUiState {
        val monthKey = currentMonthKey()
        val storedMonth = prefs.getString(KEY_QUOTA_MONTH, monthKey)
        val usedSec = if (storedMonth == monthKey) {
            prefs.getLong(KEY_QUOTA_SECONDS, 0L)
        } else {
            prefs.edit().putString(KEY_QUOTA_MONTH, monthKey).putLong(KEY_QUOTA_SECONDS, 0L).apply()
            0L
        }
        return SubscriptionUiState(
            isProSubscriber = prefs.getBoolean(KEY_IS_PRO_SUB, false),
            isLifetimePro = prefs.getBoolean(KEY_IS_PRO_LIFETIME, false),
            debugOverrideActive = BuildConfig.DEBUG && prefs.getBoolean(KEY_DEBUG_PRO, false),
            freeSecondsUsedThisMonth = usedSec
        )
    }

    fun startConnection() {
        if (billingClient.isReady) {
            queryAllProducts()
            return
        }
        runCatching {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryAllProducts()
                    } else {
                        _state.update { it.copy(isStoreReady = false) }
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _state.update { it.copy(isStoreReady = false) }
                }
            })
        }
    }

    private fun queryAllProducts() {
        querySubscriptionDetails()
        queryLifetimeDetails()
        restorePurchases(silent = true)
    }

    private fun querySubscriptionDetails() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(SUBSCRIPTION_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        billingClient.queryProductDetailsAsync(params) { result, queryResult ->
            val details = queryResult.productDetailsList
                .firstOrNull { it.productId == SUBSCRIPTION_PRODUCT_ID }
            if (result.responseCode == BillingClient.BillingResponseCode.OK && details != null) {
                cachedSubsDetails = details
                val offers = details.subscriptionOfferDetails.orEmpty()

                val monthlyOffer = pickBestOfferForBasePlan(offers, PurchaseOption.MONTHLY.id)
                val annualOffer = pickBestOfferForBasePlan(offers, PurchaseOption.ANNUAL.id)

                monthlyOfferToken = monthlyOffer?.offerToken
                annualOfferToken = annualOffer?.offerToken

                val monthlyFormatted = monthlyOffer?.pricingPhases?.pricingPhaseList
                    ?.lastOrNull()?.formattedPrice ?: "6,99 €"
                val annualFormatted = annualOffer?.pricingPhases?.pricingPhaseList
                    ?.lastOrNull()?.formattedPrice ?: "39,99 €"
                val annualHasTrial = annualOffer?.pricingPhases?.pricingPhaseList
                    ?.any { it.priceAmountMicros == 0L } ?: true

                _state.update {
                    it.copy(
                        isStoreReady = true,
                        monthlyPrice = monthlyFormatted,
                        annualPrice = annualFormatted,
                        hasAnnualFreeTrial = annualHasTrial
                    )
                }
            }
        }
    }

    private fun queryLifetimeDetails() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(LIFETIME_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        billingClient.queryProductDetailsAsync(params) { result, queryResult ->
            val details = queryResult.productDetailsList
                .firstOrNull { it.productId == LIFETIME_PRODUCT_ID }
            if (result.responseCode == BillingClient.BillingResponseCode.OK && details != null) {
                cachedLifetimeDetails = details
                val price = details.oneTimePurchaseOfferDetails?.formattedPrice ?: "69,99 €"
                _state.update { it.copy(isStoreReady = true, lifetimePrice = price) }
            }
        }
    }

    private fun pickBestOfferForBasePlan(
        offers: List<ProductDetails.SubscriptionOfferDetails>,
        basePlanId: String
    ): ProductDetails.SubscriptionOfferDetails? {
        val matching = offers.filter { it.basePlanId == basePlanId }
        return matching.firstOrNull { !it.offerId.isNullOrBlank() } ?: matching.firstOrNull()
    }

    fun launchPurchaseFlow(activity: Activity, option: PurchaseOption) {
        if (!billingClient.isReady) {
            _state.update { it.copy(lastMessage = "Google Play unavailable") }
            startConnection()
            return
        }

        val productParams = when (option) {
            PurchaseOption.LIFETIME -> {
                val details = cachedLifetimeDetails
                if (details == null) {
                    _state.update {
                        it.copy(lastMessage = "Play Console product pending ($LIFETIME_PRODUCT_ID)")
                    }
                    queryLifetimeDetails()
                    return
                }
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                    .build()
            }

            PurchaseOption.MONTHLY, PurchaseOption.ANNUAL -> {
                val details = cachedSubsDetails
                val token = if (option == PurchaseOption.MONTHLY) monthlyOfferToken else annualOfferToken
                if (details == null || token.isNullOrBlank()) {
                    _state.update {
                        it.copy(lastMessage = "Play Console product pending ($SUBSCRIPTION_PRODUCT_ID / ${option.id})")
                    }
                    querySubscriptionDetails()
                    return
                }
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                    .setOfferToken(token)
                    .build()
            }
        }

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        _state.update { it.copy(isPurchasing = true, lastMessage = null) }
        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.update {
                it.copy(isPurchasing = false, lastMessage = result.debugMessage)
            }
        }
    }

    fun restorePurchases(silent: Boolean = false) {
        if (!billingClient.isReady) {
            if (!silent) {
                _state.update { it.copy(lastMessage = "Google Play unavailable") }
            }
            return
        }

        val subsParams = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val inappParams = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(subsParams) { subRes, subList ->
            val hasActiveSub = subRes.responseCode == BillingClient.BillingResponseCode.OK &&
                subList.any { purchase ->
                    val match = purchase.products.contains(SUBSCRIPTION_PRODUCT_ID) &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    if (match) acknowledgeIfNeeded(purchase)
                    match
                }
            if (subRes.responseCode == BillingClient.BillingResponseCode.OK) {
                persistProSubscription(hasActiveSub)
            }

            billingClient.queryPurchasesAsync(inappParams) { inappRes, inappList ->
                val hasLifetime = inappRes.responseCode == BillingClient.BillingResponseCode.OK &&
                    inappList.any { purchase ->
                        val match = purchase.products.contains(LIFETIME_PRODUCT_ID) &&
                            purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                        if (match) acknowledgeIfNeeded(purchase)
                        match
                    }
                if (inappRes.responseCode == BillingClient.BillingResponseCode.OK) {
                    persistLifetimePro(hasLifetime)
                }

                if (!silent) {
                    _state.update {
                        it.copy(
                            lastMessage = if (hasActiveSub || hasLifetime) {
                                "SafeScribe Pro restored!"
                            } else {
                                "No active SafeScribe Pro purchase found."
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        _state.update { it.copy(isPurchasing = false) }
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { purchase ->
                    if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                        when {
                            purchase.products.contains(LIFETIME_PRODUCT_ID) -> {
                                acknowledgeIfNeeded(purchase)
                                persistLifetimePro(true)
                                _state.update { it.copy(lastMessage = "SafeScribe Pro Lifetime unlocked!") }
                            }
                            purchase.products.contains(SUBSCRIPTION_PRODUCT_ID) -> {
                                acknowledgeIfNeeded(purchase)
                                persistProSubscription(true)
                                _state.update { it.copy(lastMessage = "SafeScribe Pro unlocked!") }
                            }
                        }
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> _state.update { it.copy(lastMessage = result.debugMessage) }
        }
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val ack = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.acknowledgePurchase(ack) { }
    }

    private fun persistProSubscription(active: Boolean) {
        prefs.edit().putBoolean(KEY_IS_PRO_SUB, active).apply()
        _state.update { it.copy(isProSubscriber = active) }
    }

    private fun persistLifetimePro(active: Boolean) {
        prefs.edit().putBoolean(KEY_IS_PRO_LIFETIME, active).apply()
        _state.update { it.copy(isLifetimePro = active) }
    }

    fun canTranscribeDuration(audioDurationMs: Long): Boolean {
        val st = _state.value
        if (st.isPro) return true
        refreshMonthIfRolledOver()
        val neededSec = (audioDurationMs / 1000L).coerceAtLeast(1L)
        return (_state.value.freeSecondsUsedThisMonth + neededSec) <= FREE_MONTHLY_SECONDS
    }

    fun recordFreeTranscriptionUsage(audioDurationMs: Long) {
        if (_state.value.isPro) return
        refreshMonthIfRolledOver()
        val addedSec = (audioDurationMs / 1000L).coerceAtLeast(1L)
        val updated = (_state.value.freeSecondsUsedThisMonth + addedSec).coerceAtMost(FREE_MONTHLY_SECONDS)
        prefs.edit()
            .putString(KEY_QUOTA_MONTH, currentMonthKey())
            .putLong(KEY_QUOTA_SECONDS, updated)
            .apply()
        _state.update { it.copy(freeSecondsUsedThisMonth = updated) }
    }

    private fun refreshMonthIfRolledOver() {
        val month = currentMonthKey()
        if (prefs.getString(KEY_QUOTA_MONTH, null) != month) {
            prefs.edit().putString(KEY_QUOTA_MONTH, month).putLong(KEY_QUOTA_SECONDS, 0L).apply()
            _state.update { it.copy(freeSecondsUsedThisMonth = 0L) }
        }
    }

    /**
     * Strictly debug-only helper so developers can test Pro flows locally before configuring
     * products in Play Console. Always disabled and hidden in release builds.
     */
    fun setDebugProOverride(enabled: Boolean) {
        if (!BuildConfig.DEBUG) return
        prefs.edit().putBoolean(KEY_DEBUG_PRO, enabled).apply()
        _state.update { it.copy(debugOverrideActive = enabled) }
    }

    fun clearMessage() {
        _state.update { it.copy(lastMessage = null) }
    }

    fun close() {
        runCatching { billingClient.endConnection() }
    }

    private fun currentMonthKey(): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

    companion object {
        const val SUBSCRIPTION_PRODUCT_ID = "safescribe_pro"
        const val LIFETIME_PRODUCT_ID = "safescribe_pro_lifetime"
        const val FREE_MONTHLY_SECONDS = 30L * 60L // 30 minutes / month free offline transcription

        private const val PREFS_NAME = "safescribe_billing"
        private const val KEY_IS_PRO_SUB = "is_pro_subscriber"
        private const val KEY_IS_PRO_LIFETIME = "is_pro_lifetime"
        private const val KEY_DEBUG_PRO = "debug_pro_override"
        private const val KEY_QUOTA_MONTH = "quota_month"
        private const val KEY_QUOTA_SECONDS = "quota_seconds"
    }
}
