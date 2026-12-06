package com.example.data.cloud

import android.util.Base64
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class GatewayCheckoutInitResult(
    val ok: Boolean,
    val gatewayOrderId: String = "",
    val paymentUrl: String = "",
    val upiIntentUri: String = "",
    val payuFormFields: Map<String, String> = emptyMap(),
    val statusMessage: String = "",
    val errorMessage: String? = null
)

data class RazorpayStatusCheckResult(
    val ok: Boolean,
    val isPaid: Boolean = false,
    val status: String = "",
    val razorpayPaymentId: String = "",
    val message: String = ""
)

/**
 * Handles Indian payment gateway checkout creation & verification across:
 * 1. Zero-Fee Direct UPI (NPCI upi://pay intent & scannable QR code - 0% gateway fee)
 * 2. Razorpay Payment Links REST API (UPI, Cards, NetBanking, Wallets in INR)
 * 3. PayU India Hosted Checkout (SHA-512 signed checkout parameters)
 *
 * API credentials for Razorpay & PayU are injected via BuildConfig from AI Studio Secrets (.env).
 */
class PaymentGatewayManager {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun isRazorpayConfigured(): Boolean {
        val keyId = BuildConfig.RAZORPAY_KEY_ID.trim()
        val keySecret = BuildConfig.RAZORPAY_KEY_SECRET.trim()
        return keyId.isNotEmpty() &&
            keySecret.isNotEmpty() &&
            !keyId.contains("PLACEHOLDER", ignoreCase = true) &&
            !keySecret.contains("PLACEHOLDER", ignoreCase = true)
    }

    fun isPayuConfigured(): Boolean {
        val key = BuildConfig.PAYU_MERCHANT_KEY.trim()
        val salt = BuildConfig.PAYU_MERCHANT_SALT.trim()
        return key.isNotEmpty() &&
            salt.isNotEmpty() &&
            !key.contains("PLACEHOLDER", ignoreCase = true) &&
            !salt.contains("PLACEHOLDER", ignoreCase = true)
    }

    fun razorpayModeLabel(): String {
        val keyId = BuildConfig.RAZORPAY_KEY_ID.trim()
        return when {
            !isRazorpayConfigured() -> "Disabled (Planned for Future Update)"
            keyId.startsWith("rzp_live_") -> "Live Mode Configured"
            keyId.startsWith("rzp_test_") -> "Test Mode Configured"
            else -> "Configured"
        }
    }

    fun payuModeLabel(testMode: Boolean): String {
        return when {
            !isPayuConfigured() -> "Keys Not Set (Add in AI Studio Secrets)"
            testMode -> "PayU Sandbox (Test Mode)"
            else -> "PayU Production (Live Mode)"
        }
    }

    /**
     * Generates a 0% fee NPCI UPI deep link & QR payload.
     */
    fun buildDirectUpiCheckout(
        orderRef: String,
        amountInr: Long,
        planName: String,
        billingConfig: BillingConfig
    ): GatewayCheckoutInitResult {
        val vpa = billingConfig.upiVpa.trim()
        if (vpa.isEmpty() || !vpa.contains("@")) {
            return GatewayCheckoutInitResult(
                ok = false,
                errorMessage = "Merchant UPI ID is not configured yet. Ask the Admin to set the UPI VPA in Admin Panel -> Gateways."
            )
        }
        val merchantName = billingConfig.merchantName.trim().ifBlank { "TelePulse" }.take(24)
        val note = "TelePulse $orderRef".take(36)
        val encodedVpa = URLEncoder.encode(vpa, StandardCharsets.UTF_8.name())
        val encodedName = URLEncoder.encode(merchantName, StandardCharsets.UTF_8.name())
        val encodedNote = URLEncoder.encode(note, StandardCharsets.UTF_8.name())

        val upiUri = "upi://pay?pa=$encodedVpa&pn=$encodedName&am=$amountInr&cu=INR&tn=$encodedNote"
        return GatewayCheckoutInitResult(
            ok = true,
            gatewayOrderId = orderRef,
            paymentUrl = upiUri,
            upiIntentUri = upiUri,
            statusMessage = "Scan the UPI QR or tap Pay via UPI App, then submit your 12-digit UTR reference."
        )
    }

    /**
     * Creates a real Razorpay Payment Link in INR via https://api.razorpay.com/v1/payment_links.
     */
    suspend fun createRazorpayPaymentLink(
        orderRef: String,
        amountInr: Long,
        planName: String,
        customerName: String,
        customerEmail: String
    ): GatewayCheckoutInitResult = withContext(Dispatchers.IO) {
        if (!isRazorpayConfigured()) {
            return@withContext GatewayCheckoutInitResult(
                ok = false,
                errorMessage = "Razorpay is disabled for now and planned for a future update. Use Zero-Fee Direct UPI or PayU India today (or add RAZORPAY_KEY_ID & RAZORPAY_KEY_SECRET in AI Studio Secrets when ready)."
            )
        }
        try {
            val keyId = BuildConfig.RAZORPAY_KEY_ID.trim()
            val keySecret = BuildConfig.RAZORPAY_KEY_SECRET.trim()
            val authToken = Base64.encodeToString(
                "$keyId:$keySecret".toByteArray(StandardCharsets.UTF_8),
                Base64.NO_WRAP
            )

            val payload = JSONObject().apply {
                put("amount", amountInr * 100L) // Razorpay expects paise
                put("currency", "INR")
                put("accept_partial", false)
                put("reference_id", orderRef.take(40))
                put("description", "TelePulse Subscription - $planName".take(200))
                put("customer", JSONObject().apply {
                    put("name", customerName.ifBlank { "TelePulse Subscriber" }.take(60))
                    if (customerEmail.isNotBlank()) {
                        put("email", customerEmail.take(120))
                    }
                })
                put("notify", JSONObject().apply {
                    put("sms", false)
                    put("email", customerEmail.isNotBlank())
                })
                put("reminder_enable", false)
                put("notes", JSONObject().apply {
                    put("app", "TelePulse")
                    put("plan", planName.take(60))
                    put("order_ref", orderRef.take(40))
                })
            }

            val req = Request.Builder()
                .url("https://api.razorpay.com/v1/payment_links")
                .header("Authorization", "Basic $authToken")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDesc = try {
                        JSONObject(rawBody).optJSONObject("error")?.optString("description")
                    } catch (_: Exception) {
                        null
                    }
                    return@withContext GatewayCheckoutInitResult(
                        ok = false,
                        errorMessage = "Razorpay HTTP ${resp.code}: ${errDesc ?: "Unable to create payment link. Check Razorpay API keys."}"
                    )
                }
                val json = JSONObject(rawBody)
                val linkId = json.optString("id", orderRef)
                val shortUrl = json.optString("short_url", "")
                if (shortUrl.isBlank()) {
                    return@withContext GatewayCheckoutInitResult(
                        ok = false,
                        errorMessage = "Razorpay did not return a checkout URL."
                    )
                }
                GatewayCheckoutInitResult(
                    ok = true,
                    gatewayOrderId = linkId,
                    paymentUrl = shortUrl,
                    statusMessage = "Razorpay Payment Link created ($linkId). Complete payment in browser, then submit or verify."
                )
            }
        } catch (e: Exception) {
            GatewayCheckoutInitResult(
                ok = false,
                errorMessage = "Razorpay network error: ${e.localizedMessage ?: "Check internet connection"}"
            )
        }
    }

    /**
     * Queries Razorpay Payment Links API live to verify whether a payment link has been paid.
     */
    suspend fun verifyRazorpayPaymentLink(paymentLinkId: String): RazorpayStatusCheckResult =
        withContext(Dispatchers.IO) {
            val cleanId = paymentLinkId.trim()
            if (!isRazorpayConfigured()) {
                return@withContext RazorpayStatusCheckResult(
                    ok = false,
                    message = "Razorpay API keys are not configured in AI Studio Secrets."
                )
            }
            if (!cleanId.startsWith("plink_")) {
                return@withContext RazorpayStatusCheckResult(
                    ok = false,
                    message = "Order ID '$cleanId' is not a Razorpay Payment Link ID (expected plink_...)."
                )
            }
            try {
                val keyId = BuildConfig.RAZORPAY_KEY_ID.trim()
                val keySecret = BuildConfig.RAZORPAY_KEY_SECRET.trim()
                val authToken = Base64.encodeToString(
                    "$keyId:$keySecret".toByteArray(StandardCharsets.UTF_8),
                    Base64.NO_WRAP
                )
                val req = Request.Builder()
                    .url("https://api.razorpay.com/v1/payment_links/$cleanId")
                    .header("Authorization", "Basic $authToken")
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val errDesc = try {
                            JSONObject(rawBody).optJSONObject("error")?.optString("description")
                        } catch (_: Exception) {
                            null
                        }
                        return@withContext RazorpayStatusCheckResult(
                            ok = false,
                            message = "Razorpay HTTP ${resp.code}: ${errDesc ?: "Verification failed"}"
                        )
                    }
                    val json = JSONObject(rawBody)
                    val status = json.optString("status", "unknown")
                    val payments = json.optJSONArray("payments")
                    var paymentId = ""
                    if (payments != null && payments.length() > 0) {
                        paymentId = payments.optJSONObject(0)?.optString("payment_id", "").orEmpty()
                    }
                    val paid = status.equals("paid", ignoreCase = true)
                    RazorpayStatusCheckResult(
                        ok = true,
                        isPaid = paid,
                        status = status,
                        razorpayPaymentId = paymentId,
                        message = if (paid) {
                            "Razorpay confirmed PAID (${paymentId.ifBlank { cleanId }})."
                        } else {
                            "Razorpay link status is currently '$status'."
                        }
                    )
                }
            } catch (e: Exception) {
                RazorpayStatusCheckResult(
                    ok = false,
                    message = "Razorpay verification network error: ${e.localizedMessage ?: "Retry"}"
                )
            }
        }

    /**
     * Generates a SHA-512 signed PayU India Hosted Checkout payload.
     */
    fun buildPayuCheckout(
        orderRef: String,
        amountInr: Long,
        planName: String,
        customerName: String,
        customerEmail: String,
        testMode: Boolean
    ): GatewayCheckoutInitResult {
        if (!isPayuConfigured()) {
            return GatewayCheckoutInitResult(
                ok = false,
                errorMessage = "PayU India credentials are not configured. Add PAYU_MERCHANT_KEY and PAYU_MERCHANT_SALT in the AI Studio Secrets panel, or use Zero-Fee Direct UPI."
            )
        }
        val key = BuildConfig.PAYU_MERCHANT_KEY.trim()
        val salt = BuildConfig.PAYU_MERCHANT_SALT.trim()
        val amountStr = "$amountInr.00"
        val productInfo = "TelePulse $planName".replace("|", " ").take(80)
        val firstName = customerName.trim().ifBlank { "Subscriber" }.replace("|", " ").take(50)
        val email = customerEmail.trim().ifBlank { "subscriber@telepulse.app" }.replace("|", " ").take(100)

        // PayU official hash format: sha512(key|txnid|amount|productinfo|firstname|email|udf1|udf2|udf3|udf4|udf5||||||SALT)
        val hashInput = "$key|$orderRef|$amountStr|$productInfo|$firstName|$email|||||||||||$salt"
        val hash = sha512Hex(hashInput)

        val endpoint = if (testMode) "https://test.payu.in/_payment" else "https://secure.payu.in/_payment"
        val fields = linkedMapOf(
            "key" to key,
            "txnid" to orderRef,
            "amount" to amountStr,
            "productinfo" to productInfo,
            "firstname" to firstName,
            "email" to email,
            "phone" to "9999999999",
            "surl" to "https://api.payu.in/public/success",
            "furl" to "https://api.payu.in/public/failure",
            "hash" to hash
        )
        return GatewayCheckoutInitResult(
            ok = true,
            gatewayOrderId = orderRef,
            paymentUrl = endpoint,
            payuFormFields = fields,
            statusMessage = "PayU SHA-512 checkout prepared ($orderRef). Complete payment on PayU and enter the PayU Transaction ID."
        )
    }

    /**
     * Generates a self-submitting HTML form for launching PayU Hosted Checkout safely inside a browser or Custom Tab / WebView.
     */
    fun buildPayuAutoPostHtml(endpoint: String, fields: Map<String, String>): String {
        val inputs = fields.entries.joinToString("\n") { (k, v) ->
            val safeK = escapeHtml(k)
            val safeV = escapeHtml(v)
            """<input type="hidden" name="$safeK" value="$safeV" />"""
        }
        val safeAction = escapeHtml(endpoint)
        return """<!DOCTYPE html>
<html><head><meta charset="UTF-8"><title>Redirecting to PayU India...</title></head>
<body style="font-family:sans-serif;background:#0b1320;color:#f1f5f9;display:flex;align-items:center;justify-content:center;min-height:100vh;">
<div style="text-align:center;">
  <h3>Redirecting to PayU India Secure Checkout...</h3>
  <form id="payuForm" method="POST" action="$safeAction">
    $inputs
    <noscript><button type="submit">Continue to PayU</button></noscript>
  </form>
</div>
<script>document.getElementById('payuForm').submit();</script>
</body></html>"""
    }

    private fun sha512Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-512")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
