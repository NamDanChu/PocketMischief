package com.pocketmischief.app.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.pocketmischief.app.BuildConfig
import com.pocketmischief.app.economy.ChuruWallet

data class ChuruProductSpec(
    val productId: String,
    val title: String,
    val churuAmount: Int,
    val fallbackPriceLabel: String
)

class BillingManager(
    context: Context,
    private val wallet: ChuruWallet,
    private val onProductsUpdated: (Map<String, ProductDetails>) -> Unit,
    private val onPurchaseFeedback: (String) -> Unit
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    val isBillingEnabled: Boolean = BuildConfig.ENABLE_BILLING

    private var billingClient: BillingClient? = null
    private val productDetailsMap = LinkedHashMap<String, ProductDetails>()
    private var isConnected = false
    private var isConnecting = false

    fun start() {
        if (!isBillingEnabled) return
        if (billingClient == null) {
            billingClient = BillingClient.newBuilder(appContext)
                .setListener(this)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .build()
                )
                // PBL 8+: reconnect to Play automatically on the next API call after a disconnect.
                .enableAutoServiceReconnection()
                .build()
        }
        connectIfNeeded()
    }

    fun end() {
        billingClient?.endConnection()
        billingClient = null
        isConnected = false
        isConnecting = false
    }

    /**
     * Picks the one-time offer to sell. PBL 8+ can return several purchase options/offers per
     * one-time product via [ProductDetails.getOneTimePurchaseOfferDetailsList]; prefer the plain
     * base purchase option (no offerId) and fall back to the legacy single-offer accessor.
     */
    private fun oneTimeOffer(details: ProductDetails): ProductDetails.OneTimePurchaseOfferDetails? {
        val offers = details.oneTimePurchaseOfferDetailsList.orEmpty()
        return offers.firstOrNull { it.offerId.isNullOrBlank() }
            ?: offers.firstOrNull()
            ?: details.oneTimePurchaseOfferDetails
    }

    fun getFormattedPrice(productId: String): String {
        val details = productDetailsMap[productId]
        val live = details?.let { oneTimeOffer(it)?.formattedPrice }
        if (!live.isNullOrBlank()) return live
        val fallback = PRODUCTS.firstOrNull { it.productId == productId }?.fallbackPriceLabel
        return if (isBillingEnabled) {
            if (fallback != null) "$fallback (예정)" else "가격 불러오는 중"
        } else {
            fallback ?: "-"
        }
    }

    fun isProductReady(productId: String): Boolean =
        isBillingEnabled && isConnected && productDetailsMap.containsKey(productId)

    fun launchPurchase(activity: Activity, productId: String) {
        if (!isBillingEnabled) {
            onPurchaseFeedback("플레이 스토어 버전에서만 구매할 수 있어요.")
            return
        }
        val client = billingClient
        val details = productDetailsMap[productId]
        if (client == null || !isConnected || details == null) {
            onPurchaseFeedback("Google Play 상품 정보를 불러오는 중이에요. 잠시 후 다시 시도해 주세요.")
            connectIfNeeded()
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
        // Pass the offer token of the offer whose price is displayed, when Play provides one.
        oneTimeOffer(details)?.offerToken?.takeIf { it.isNotBlank() }?.let { productParams.setOfferToken(it) }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams.build()))
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            onPurchaseFeedback(launchFailureMessage(result))
        }
    }

    private fun launchFailureMessage(result: BillingResult): String =
        if (result.onPurchasesUpdatedSubResponseCode ==
            BillingClient.OnPurchasesUpdatedSubResponseCode.PAYMENT_DECLINED_DUE_TO_INSUFFICIENT_FUNDS
        ) {
            "결제 수단의 잔액이 부족해요. 결제 수단을 확인해 주세요."
        } else {
            "결제 창을 열지 못했어요. (코드 ${result.responseCode})"
        }

    fun refreshPurchases() {
        if (!isBillingEnabled || !isConnected) return
        val client = billingClient ?: return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                purchases.forEach { handlePurchase(it) }
            }
        }
    }

    private fun connectIfNeeded() {
        val client = billingClient ?: return
        if (client.isReady) {
            isConnected = true
            isConnecting = false
            queryProducts()
            refreshPurchases()
            return
        }
        // Avoid overlapping startConnection() calls (e.g. start() followed by a quick purchase tap).
        if (isConnecting) return
        isConnecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting = false
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    isConnected = true
                    queryProducts()
                    refreshPurchases()
                } else {
                    isConnected = false
                }
            }

            override fun onBillingServiceDisconnected() {
                // With enableAutoServiceReconnection() the library reconnects on the next API call;
                // do not call startConnection() here (would duplicate connections).
                isConnected = false
                isConnecting = false
            }
        })
    }

    private fun queryProducts() {
        val client = billingClient ?: return
        val productList = PRODUCTS.map { spec ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(spec.productId)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()
        // PBL 8+: callback receives QueryProductDetailsResult (fetched + unfetched products).
        client.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetailsMap.clear()
                queryProductDetailsResult.productDetailsList.forEach { productDetailsMap[it.productId] = it }
                queryProductDetailsResult.unfetchedProductList.forEach { unfetched ->
                    // Not in the map -> purchase button stays unavailable and the fallback price is shown.
                    Log.w(TAG, "Product not fetched: ${unfetched.productId} (status ${unfetched.statusCode})")
                }
                onProductsUpdated(HashMap(productDetailsMap))
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { handlePurchase(it) }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                onPurchaseFeedback("결제가 취소되었어요.")
            }
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> {
                onPurchaseFeedback("이 기기에서는 Google Play 결제를 사용할 수 없어요.")
            }
            else -> {
                if (billingResult.onPurchasesUpdatedSubResponseCode ==
                    BillingClient.OnPurchasesUpdatedSubResponseCode.PAYMENT_DECLINED_DUE_TO_INSUFFICIENT_FUNDS
                ) {
                    onPurchaseFeedback("결제 수단의 잔액이 부족해 결제하지 못했어요.")
                } else {
                    onPurchaseFeedback("결제 처리 중 문제가 발생했어요. (코드 ${billingResult.responseCode})")
                }
            }
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> {
                onPurchaseFeedback("결제 승인 대기 중이에요. 완료되면 츄르가 자동으로 지급돼요.")
            }
            Purchase.PurchaseState.PURCHASED -> {
                consumeAndCredit(purchase)
            }
            else -> Unit
        }
    }

    private fun consumeAndCredit(purchase: Purchase) {
        val client = billingClient ?: return
        // PBL 9.2.1 deprecated Purchase.getProducts()/getQuantity(); use the per-item list,
        // falling back to the old accessors if the list is empty.
        val items = purchase.productsList.orEmpty()
        @Suppress("DEPRECATION")
        val productId = items.firstOrNull()?.productId ?: purchase.products.firstOrNull() ?: return
        val spec = PRODUCTS.firstOrNull { it.productId == productId } ?: return
        @Suppress("DEPRECATION")
        val quantity = (items.firstOrNull { it.productId == productId }?.quantity ?: purchase.quantity)
        val totalChuru = spec.churuAmount * quantity.coerceAtLeast(1)

        val consumeParams = ConsumeParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        client.consumeAsync(consumeParams) { result, _ ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val credited = wallet.creditPurchaseOnce(purchase.purchaseToken, totalChuru)
                if (credited) {
                    onPurchaseFeedback("츄르 ${totalChuru}개가 지급되었어요! 🐟")
                }
            } else {
                onPurchaseFeedback("결제 확인이 지연되고 있어요. 앱을 다시 열면 자동으로 복원돼요.")
            }
        }
    }

    companion object {
        private const val TAG = "BillingManager"

        val PRODUCTS = listOf(
            ChuruProductSpec("churu_300", "츄르 300개", 300, "₩1,200"),
            ChuruProductSpec("churu_1000", "츄르 1,000개", 1000, "₩3,300"),
            ChuruProductSpec("churu_3000", "츄르 3,000개", 3000, "₩8,800")
        )
    }
}
