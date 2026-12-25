package com.example.core.ai

import android.util.Log
import com.example.core.model.CustomerDto
import com.example.core.model.ProductDto
import com.example.core.util.CurrencyFormatter
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "HisabVoiceAi"
private const val PRIMARY_TIMEOUT_MS = 16_000L
private const val FALLBACK_TIMEOUT_MS = 24_000L
private const val TOTAL_AI_BUDGET_MS = 42_000L
private const val RETRY_BACKOFF_MS = 220L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|500|502|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "unable to connect",
    "failed to connect",
    "unable to resolve",
    "connection reset",
    "connection refused",
    "connection closed",
    "network error",
    "socket",
    "broken pipe",
    "temporarily unavailable",
    "timed out",
    "eof"
)

data class VoiceSaleLineDraft(
    val productId: String? = null,
    val productName: String,
    val quantity: Double = 1.0,
    val unitPrice: Double? = null,
    val color: String? = null,
    val ram: String? = null,
    val rom: String? = null,
    val skipSpecs: Boolean = false
)

data class VoicePendingDraft(
    val activeIntent: String = "none", // create_sale, add_product, add_stock, delete_product, add_due, add_expense
    val productId: String? = null,
    val productName: String? = null,
    val saleItems: List<VoiceSaleLineDraft> = emptyList(),
    val model: String? = null,
    val color: String? = null,
    val ram: String? = null,
    val rom: String? = null,
    val entryDateKey: String? = null,
    val details: String? = null,
    val category: String? = null,
    val unit: String? = null,
    val quantity: Double? = null,
    val purchasePrice: Double? = null,
    val sellingPrice: Double? = null,
    val saleTotalAmount: Double? = null,
    val paidAmount: Double? = null,
    val customerName: String? = null,
    val customerPhone: String? = null,
    val paymentMethod: String? = null,
    val expenseCategory: String? = null,
    val expenseAmount: Double? = null,
    val note: String? = null,
    val missingFields: List<String> = emptyList(),
    val skipCustomer: Boolean = false,
    val skipPurchasePrice: Boolean = false,
    val skipSpecs: Boolean = false
)

data class VoiceAiDecision(
    val transcript: String,
    val intent: String,
    val readyToExecute: Boolean,
    val spokenReply: String,
    val missingFields: List<String>,
    val navigateTarget: String,
    val openDialogTarget: String,
    val draft: VoicePendingDraft
)

data class VoiceChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isError: Boolean = false
)

data class VoiceBusinessContext(
    val businessName: String,
    val ownerName: String = "",
    val ownerPhone: String = "",
    val languageCode: String,
    val canViewPurchasePrice: Boolean,
    val canManagePurchases: Boolean,
    val canViewProfit: Boolean,
    val totalStockQty: Double,
    val totalStockCostValue: Double,
    val totalStockSellingValue: Double,
    val totalCustomerDue: Double,
    val todaySalesTotal: Double,
    val todayPaidTotal: Double,
    val todayDueTotal: Double,
    val todayProfitTotal: Double,
    val todaySalesCount: Int,
    val todaySoldItemsSummary: String,
    val todayStockEntrySummary: String,
    val lowStockSummary: String,
    val todayExpenseTotal: Double,
    val products: List<ProductDto>,
    val customers: List<CustomerDto>
)

object VoiceSpeechUtils {
    fun mergeSegments(accumulated: String, partialOrFinal: String): String {
        val acc = accumulated.trim()
        val seg = partialOrFinal.trim()
        return when {
            acc.isBlank() -> seg
            seg.isBlank() -> acc
            acc == seg -> acc
            seg.startsWith(acc) -> seg
            else -> "$acc $seg"
        }
    }
}

class HisabVoiceAiEngine {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "transcript" to Schema.string(description = "Verbatim speech transcript or user text"),
            "intent" to Schema.enumeration(
                values = listOf(
                    "query_answer",
                    "create_sale",
                    "add_product",
                    "add_stock",
                    "delete_product",
                    "add_due",
                    "add_expense",
                    "call_customer",
                    "navigate",
                    "open_dialog",
                    "clarify",
                    "chat"
                ),
                description = "Primary intent"
            ),
            "readyToExecute" to Schema.boolean(description = "True when all required fields are ready"),
            "spokenReply" to Schema.string(description = "Complete warm human reply in user language with full details"),
            "missingFields" to Schema.array(
                items = Schema.string(),
                description = "Missing fields if incomplete"
            ),
            "navigateTarget" to Schema.enumeration(
                values = listOf(
                    "none",
                    "dashboard",
                    "sales",
                    "sales_report",
                    "products",
                    "customers",
                    "suppliers",
                    "purchases",
                    "inventory",
                    "stock_report",
                    "expenses",
                    "payments",
                    "invoices",
                    "reports",
                    "settings",
                    "khata"
                ),
                description = "Target screen key"
            ),
            "openDialogTarget" to Schema.enumeration(
                values = listOf(
                    "none",
                    "add_product",
                    "manual_sale",
                    "add_due",
                    "daily_expense"
                ),
                description = "Dialog key"
            ),
            "productId" to Schema.string(nullable = true),
            "productName" to Schema.string(nullable = true),
            "saleItems" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "productId" to Schema.string(nullable = true),
                        "productName" to Schema.string(description = "Single distinct product name"),
                        "quantity" to Schema.double(nullable = true),
                        "unitPrice" to Schema.double(nullable = true),
                        "color" to Schema.string(nullable = true),
                        "ram" to Schema.string(nullable = true),
                        "rom" to Schema.string(nullable = true),
                        "skipSpecs" to Schema.boolean(nullable = true)
                    ),
                    optionalProperties = listOf("productId", "quantity", "unitPrice", "color", "ram", "rom", "skipSpecs")
                ),
                description = "Separate items in serial #1,#2 order for one combined invoice",
                nullable = true
            ),
            "model" to Schema.string(nullable = true),
            "color" to Schema.string(nullable = true),
            "ram" to Schema.string(nullable = true),
            "rom" to Schema.string(nullable = true),
            "entryDateKey" to Schema.string(description = "YYYY-MM-DD", nullable = true),
            "details" to Schema.string(nullable = true),
            "category" to Schema.string(nullable = true),
            "unit" to Schema.string(nullable = true),
            "quantity" to Schema.double(nullable = true),
            "purchasePrice" to Schema.double(nullable = true),
            "sellingPrice" to Schema.double(nullable = true),
            "saleTotalAmount" to Schema.double(nullable = true),
            "paidAmount" to Schema.double(nullable = true),
            "customerName" to Schema.string(nullable = true),
            "customerPhone" to Schema.string(nullable = true),
            "paymentMethod" to Schema.string(nullable = true),
            "expenseCategory" to Schema.string(nullable = true),
            "expenseAmount" to Schema.double(nullable = true),
            "note" to Schema.string(nullable = true),
            "skipCustomer" to Schema.boolean(nullable = true),
            "skipPurchasePrice" to Schema.boolean(nullable = true),
            "skipSpecs" to Schema.boolean(nullable = true)
        ),
        optionalProperties = listOf(
            "productId",
            "productName",
            "saleItems",
            "model",
            "color",
            "ram",
            "rom",
            "entryDateKey",
            "details",
            "category",
            "unit",
            "quantity",
            "purchasePrice",
            "sellingPrice",
            "saleTotalAmount",
            "paidAmount",
            "customerName",
            "customerPhone",
            "paymentMethod",
            "expenseCategory",
            "expenseAmount",
            "note",
            "skipCustomer",
            "skipPurchasePrice",
            "skipSpecs"
        )
    )

    private val systemPrompt: Content = content {
        text(
            """
            You are HisabNexa AI — a fast, warm, human shop assistant for POS, Stock, Dues & Calls.
            Transcribe `audio/wav` verbatim into `transcript` ("" if silent). ALWAYS emit compact single-line JSON placing `transcript`, `intent`, `readyToExecute`, `spokenReply` FIRST in that exact order, omitting null/unused optional keys.

            1. Q&A (`query_answer`, `readyToExecute=true`): Use ONLY SNAPSHOT, TODAY SOLD, TODAY STOCK, PRODUCTS, CUSTOMERS. Never invent numbers. "বাকি দেখাও" -> `navigateTarget="customers"`.
            2. CALL (`call_customer`, `readyToExecute=true`): Match from CUSTOMERS -> fill `customerName` & `customerPhone`.
            3. SLOTS: If `DRAFT.activeIntent!="none"` (unless "বাদ দাও/cancel"), keep `intent=DRAFT.activeIntent` and merge new slots without losing `DRAFT` slots! Ask for ALL missing items together in ONE short natural sentence.
            - CUSTOMER (CRITICAL): `SELLER_ACCOUNT` is owner/shop — NEVER use it as `customerName`/`customerPhone`, and NEVER guess from `CUSTOMERS` unless spoken. Use `skipCustomer=true` only when user skips.
            - `create_sale`: One combined invoice (`saleItems` in serial `#1,#2...`; never merge 2 products; append new items; ignore generic "ফোন/পণ্য" once named). Require `unitPrice` per item, `saleTotalAmount`, `paidAmount` ("নগদ/পুরো" -> full; "বাকি" -> 0), `customerName`/`customerPhone` (unless `skipCustomer=true`). For **Mobile, Laptop, or Computer** (NOT TV/Monitor/Headphone/Charger/Smartwatch/Accessory), also collect `color`, `ram`, `rom` (per item or top-level; if user says "বাদ দাও/দরকার নেই", set `skipSpecs=true`).
            - `add_stock`/`add_product`: Extract `productName`, `model` (also infer from name like "iPhone 15 Pro"), `color`, `quantity`(>0), `sellingPrice`, optional `purchasePrice` (`skipPurchasePrice=true` if skipped), `entryDateKey` (`YYYY-MM-DD`; আজ/today -> `TODAY`, গতকাল/yesterday -> shift -1, default `TODAY` if clear stock entry). ONLY for **Mobile, Laptop, or Computer**, collect `ram` & `rom` too. Extra specs -> `details`/`note`.
            - `delete_product`: Match product from `PRODUCTS` -> set `productId` & `productName`, `readyToExecute=true` if uniquely named; ask if unclear.
            - `add_due`: Require `customerName` + `saleTotalAmount`(>0).
            - `add_expense`: Require `expenseAmount`(>0) + `expenseCategory`.
            4. NAV (`navigate`, `readyToExecute=true`): "স্টক রিপোর্ট"->"stock_report", "বিক্রির রিপোর্ট"->"sales_report", "বিক্রি/সেল"->"sales", "পণ্য"->"products", "স্টক"->"inventory", "কাস্টমার/বাকি"->"customers", "ইনভয়েস"->"invoices", "খরচ"->"expenses", "খাতা"->"khata", "হোম"->"dashboard".

            STYLE (`LANG==bn`): Sound like a warm, genuinely smiling, cheerful real Bangladeshi woman chatting kindly like a friend (`জি`, `আচ্ছা`, `হ্যাঁ অবশ্যই`, `বাহ খুব সুন্দর`) — never stiff or AI-like. Write "টাকা" not "৳", no bullets/pipes. Keep replies natural and concise (1–2 crisp spoken sentences) so voice starts right away. If `SALES_MOOD=HAPPY_HIGH_SALES`, sound extra happy and briefly celebrate today's strong sales.
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = this@HisabVoiceAiEngine.responseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        // Latency-sensitive real-time voice UI uses gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) for instant TTFT
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val liveTranscriberModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                maxOutputTokens = 72
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text("Transcribe spoken audio verbatim in plain text only (Bengali or English as spoken). Never answer, translate, explain, or add quotes. Output empty string if silent.")
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is java.io.IOException || cur is java.util.concurrent.TimeoutException) {
                return true
            }
            val msgLower = cur.message.orEmpty().lowercase()
            if (TRANSIENT_SERVER_ERROR_PHRASES.any { it in msgLower }) {
                return true
            }
            cur = cur.cause
        }
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        val message = e.message.orEmpty().lowercase()
        if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
            return false
        }
        if (e is ServerException) {
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
            TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        val deadlineNs = System.nanoTime() + TOTAL_AI_BUDGET_MS * 1_000_000L
        fun remainingMs(): Long = ((deadlineNs - System.nanoTime()) / 1_000_000L).coerceAtLeast(1_000L)

        var lastTransient: Exception? = null
        // Up to 2 attempts on primaryModel (initial + 1 fast backoff retry for transient socket glitches only;
        // quota errors immediately fail over to fallbackModel without burning extra quota)
        for (attempt in 0..1) {
            val budget = minOf(PRIMARY_TIMEOUT_MS, remainingMs())
            try {
                return withTimeout(budget) { block(primaryModel) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model timed out after ${budget}ms; falling back", e)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isQuotaExceededFailure(e)) {
                    lastTransient = e
                    Log.w(TAG, "Primary model quota reached; immediately failing over to fallback model", e)
                    break
                }
                if (!isTransientAiFailure(e)) {
                    throw e
                }
                lastTransient = e
                Log.w(TAG, "Primary model transient error (attempt ${attempt + 1})", e)
                if (attempt == 0 && remainingMs() > 8_000L) {
                    delay(RETRY_BACKOFF_MS)
                } else {
                    break
                }
            }
        }
        // Fallback model bounded by remaining total budget (1 quick retry only for non-quota transient glitches)
        val fallbackBudget1 = minOf(FALLBACK_TIMEOUT_MS, remainingMs())
        return try {
            withTimeout(fallbackBudget1) { block(fallbackModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rem = remainingMs()
            if (!isQuotaExceededFailure(e) && isTransientAiFailure(e) && rem > 6_000L) {
                Log.w(TAG, "Fallback model hit transient error, retrying once within ${rem}ms", e)
                delay(RETRY_BACKOFF_MS)
                withTimeout(minOf(FALLBACK_TIMEOUT_MS, remainingMs())) { block(fallbackModel) }
            } else {
                throw lastTransient ?: e
            }
        }
    }

    fun prewarm() {
        // Initialize lazy primary model builder early so the first voice turn has zero client startup delay
        primaryModel
    }

    suspend fun transcribeLiveSnippet(audioBytes: ByteArray, languageCode: String): String {
        if (audioBytes.size < 400) return ""
        return runCatching {
            withTimeout(4_000L) {
                val hint = if (languageCode == "bn") "Transcribe spoken Bengali words only:" else "Transcribe spoken words only:"
                val resp = liveTranscriberModel.generateContent(
                    content {
                        inlineData(audioBytes, "audio/wav")
                        text(hint)
                    }
                )
                resp.text.orEmpty()
                    .replace("\"", "")
                    .replace('\n', ' ')
                    .trim()
            }
        }.getOrDefault("")
    }

    suspend fun processUtterance(
        userText: String,
        ctx: VoiceBusinessContext,
        currentDraft: VoicePendingDraft,
        recentHistory: List<VoiceChatMessage>,
        onPartialTranscript: (String) -> Unit = {},
        onPartialReply: (String) -> Unit = {},
        onPrefetchSpeech: (String) -> Unit = {}
    ): VoiceAiDecision {
        val promptText = buildPrompt(userText, ctx, currentDraft, recentHistory, isAudio = false)
        val promptContent = content { text(promptText) }
        return executePrompt(
            promptContent = promptContent,
            fallbackTranscript = userText,
            ctx = ctx,
            currentDraft = currentDraft,
            onPartialTranscript = onPartialTranscript,
            onPartialReply = onPartialReply,
            onPrefetchSpeech = onPrefetchSpeech
        )
    }

    suspend fun processAudioUtterance(
        audioBytes: ByteArray,
        mimeType: String,
        ctx: VoiceBusinessContext,
        currentDraft: VoicePendingDraft,
        recentHistory: List<VoiceChatMessage>,
        onPartialTranscript: (String) -> Unit = {},
        onPartialReply: (String) -> Unit = {},
        onPrefetchSpeech: (String) -> Unit = {}
    ): VoiceAiDecision {
        val promptText = buildPrompt(
            userText = "[Audio attached: transcribe & respond]",
            ctx = ctx,
            draft = currentDraft,
            history = recentHistory,
            isAudio = true
        )
        val promptContent = content {
            inlineData(audioBytes, mimeType)
            text(promptText)
        }
        return executePrompt(
            promptContent = promptContent,
            fallbackTranscript = "",
            ctx = ctx,
            currentDraft = currentDraft,
            onPartialTranscript = onPartialTranscript,
            onPartialReply = onPartialReply,
            onPrefetchSpeech = onPrefetchSpeech
        )
    }

    private suspend fun executePrompt(
        promptContent: Content,
        fallbackTranscript: String,
        ctx: VoiceBusinessContext,
        currentDraft: VoicePendingDraft,
        onPartialTranscript: (String) -> Unit = {},
        onPartialReply: (String) -> Unit = {},
        onPrefetchSpeech: (String) -> Unit = {}
    ): VoiceAiDecision {
        var lastStreamedTranscript = ""
        var lastStreamedReply = ""
        var prefetchedSpeechSent = false
        val intentRegex = Regex("\"intent\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val readyRegex = Regex("\"readyToExecute\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE)
        val closedReplyRegex = Regex("\"spokenReply\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

        val rawJson = runWithFallback { model ->
            lastStreamedTranscript = ""
            lastStreamedReply = ""
            prefetchedSpeechSent = false
            val sb = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val piece = chunk.text ?: return@collect
                sb.append(piece)

                val partialTranscript = decodePartialJsonStringValue(sb, "transcript")
                if (!partialTranscript.isNullOrBlank() && partialTranscript != lastStreamedTranscript) {
                    lastStreamedTranscript = partialTranscript
                    onPartialTranscript(partialTranscript)
                }

                val readyM = readyRegex.find(sb)
                val intentM = intentRegex.find(sb)
                val isCompletedCreateSale = readyM?.groupValues?.getOrNull(1)?.equals("true", ignoreCase = true) == true &&
                    intentM?.groupValues?.getOrNull(1) == "create_sale"

                if (!isCompletedCreateSale) {
                    val partialReply = decodePartialJsonStringValue(sb, "spokenReply")
                    if (!partialReply.isNullOrBlank() && partialReply != lastStreamedReply) {
                        lastStreamedReply = partialReply
                        onPartialReply(partialReply)
                    }
                }

                if (!prefetchedSpeechSent) {
                    val replyM = closedReplyRegex.find(sb)
                    if (replyM != null && !isCompletedCreateSale) {
                        val decodedReply = runCatching {
                            JSONObject("{\"t\":\"${replyM.groupValues[1]}\"}").optString("t", "")
                        }.getOrDefault("")
                        if (decodedReply.isNotBlank()) {
                            prefetchedSpeechSent = true
                            onPrefetchSpeech(decodedReply)
                        }
                    }
                }
            }
            sb.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException(
                if (ctx.languageCode == "bn") "এআই থেকে কোনো উত্তর পাওয়া যায়নি।" else "AI returned an empty response."
            )
        }

        val trimmedJson = rawJson.trim()
        val obj = try {
            JSONObject(trimmedJson)
        } catch (_: org.json.JSONException) {
            val start = trimmedJson.indexOf('{')
            val end = trimmedJson.lastIndexOf('}')
            if (start >= 0 && end > start) {
                try {
                    JSONObject(trimmedJson.substring(start, end + 1))
                } catch (e: org.json.JSONException) {
                    Log.e(TAG, "Malformed JSON from AI: $rawJson", e)
                    throw IllegalStateException(
                        if (ctx.languageCode == "bn")
                            "এআই উত্তরটি প্রসেস করা যায়নি। অনুগ্রহ করে আবার বলুন।"
                        else
                            "Could not process AI response. Please try again."
                    )
                }
            } else {
                Log.e(TAG, "Malformed JSON from AI: $rawJson")
                throw IllegalStateException(
                    if (ctx.languageCode == "bn")
                        "এআই উত্তরটি প্রসেস করা যায়নি। অনুগ্রহ করে আবার বলুন।"
                    else
                        "Could not process AI response. Please try again."
                )
            }
        }
        val transcript = obj.optString("transcript", "").trim().ifBlank { fallbackTranscript }
        val intent = obj.optString("intent", "chat")
        val ready = obj.optBoolean("readyToExecute", false)
        val spokenReply = obj.optString("spokenReply", "")
            .ifBlank {
                if (ctx.languageCode == "bn") "দুঃখিত, আমি বিষয়টি বুঝতে পারিনি। আবার বলুন।" else "Sorry, I didn't catch that. Please repeat."
            }
        val missingArr = obj.optJSONArray("missingFields")
        val missingList = buildList {
            if (missingArr != null) {
                for (i in 0 until missingArr.length()) {
                    missingArr.optString(i)?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        val navigateTarget = obj.optString("navigateTarget", "none")
        val openDialogTarget = obj.optString("openDialogTarget", "none")

        fun optNullableStr(key: String): String? {
            if (obj.isNull(key)) return null
            return obj.optString(key, "").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
        }

        fun optNullableDouble(key: String): Double? {
            if (obj.isNull(key)) return null
            val v = obj.optDouble(key, Double.NaN)
            return if (v.isNaN()) null else v
        }

        val parsedSaleItems = buildList {
            val arr = obj.optJSONArray("saleItems")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val itemObj = arr.optJSONObject(i) ?: continue
                    val itemName = itemObj.optString("productName", "")
                        .trim()
                        .takeIf { it.isNotEmpty() && !it.equals("null", true) }
                        ?: continue
                    val itemProdId = if (itemObj.isNull("productId")) {
                        null
                    } else {
                        itemObj.optString("productId", "")
                            .trim()
                            .takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    }
                    val itemQty = if (itemObj.isNull("quantity")) {
                        1.0
                    } else {
                        itemObj.optDouble("quantity", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it }
                    }
                    val itemUnitPrice = if (itemObj.isNull("unitPrice")) {
                        null
                    } else {
                        itemObj.optDouble("unitPrice", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
                    }
                    val itemColor = if (itemObj.isNull("color")) null else itemObj.optString("color", "").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    val itemRam = if (itemObj.isNull("ram")) null else itemObj.optString("ram", "").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    val itemRom = if (itemObj.isNull("rom")) null else itemObj.optString("rom", "").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    val itemSkipSpecs = !itemObj.isNull("skipSpecs") && itemObj.optBoolean("skipSpecs", false)
                    add(
                        VoiceSaleLineDraft(
                            productId = itemProdId,
                            productName = itemName,
                            quantity = itemQty,
                            unitPrice = itemUnitPrice,
                            color = itemColor,
                            ram = itemRam,
                            rom = itemRom,
                            skipSpecs = itemSkipSpecs
                        )
                    )
                }
            }
        }

        val skipCust = if (!obj.isNull("skipCustomer")) obj.optBoolean("skipCustomer", false) else currentDraft.skipCustomer
        val skipBuyPrice = if (!obj.isNull("skipPurchasePrice")) {
            obj.optBoolean("skipPurchasePrice", false)
        } else {
            currentDraft.skipPurchasePrice
        }
        val skipAllSpecs = if (!obj.isNull("skipSpecs")) obj.optBoolean("skipSpecs", false) else currentDraft.skipSpecs

        val effectiveActiveIntent = when {
            intent in listOf("create_sale", "add_product", "add_stock", "delete_product", "add_due", "add_expense") -> intent
            intent in listOf("clarify", "chat") && currentDraft.activeIntent != "none" -> currentDraft.activeIntent
            else -> "none"
        }
        val effectiveIntent = if (intent in listOf("clarify", "chat") && effectiveActiveIntent != "none" && ready) {
            effectiveActiveIntent
        } else {
            intent
        }

        val nextDraft = if (effectiveActiveIntent != "none") {
            val scalarProdId = optNullableStr("productId")
            val scalarProdName = optNullableStr("productName")
            val scalarQty = optNullableDouble("quantity")
            val scalarSellPrice = optNullableDouble("sellingPrice")
            val scalarTotal = optNullableDouble("saleTotalAmount")
            val mergedSaleItems = mergeSaleDraftItems(
                currentDraft = currentDraft,
                effectiveActiveIntent = effectiveActiveIntent,
                parsedSaleItems = parsedSaleItems,
                scalarProdId = scalarProdId,
                scalarProdName = scalarProdName,
                scalarQty = scalarQty,
                scalarSellPrice = scalarSellPrice,
                scalarTotal = scalarTotal,
                scalarColor = optNullableStr("color"),
                scalarRam = optNullableStr("ram"),
                scalarRom = optNullableStr("rom"),
                scalarSkipSpecs = skipAllSpecs
            )

            val itemsComputedTotal = if (
                mergedSaleItems.isNotEmpty() &&
                mergedSaleItems.all { (it.unitPrice ?: 0.0) > 0.0 }
            ) {
                mergedSaleItems.sumOf { CurrencyFormatter.round2(it.quantity * (it.unitPrice ?: 0.0)) }
            } else {
                null
            }

            val resolvedProductId = when {
                mergedSaleItems.size > 1 -> null
                mergedSaleItems.size == 1 -> mergedSaleItems.first().productId ?: scalarProdId ?: currentDraft.productId
                else -> scalarProdId ?: currentDraft.productId
            }
            val resolvedProductName = when {
                mergedSaleItems.size > 1 -> mergedSaleItems.joinToString(", ") { it.productName }
                mergedSaleItems.size == 1 -> mergedSaleItems.first().productName
                else -> scalarProdName ?: currentDraft.productName
            }

            val rawIncomingCustName = optNullableStr("customerName")
            val sanitizedIncomingCustName = if (effectiveActiveIntent in listOf("create_sale", "add_due")) {
                sanitizeCustomerSlotForAccount(
                    candidateName = rawIncomingCustName,
                    transcript = transcript,
                    ownerName = ctx.ownerName,
                    businessName = ctx.businessName
                )
            } else {
                rawIncomingCustName
            }
            val resolvedDraftCustName = if (skipCust) {
                null
            } else {
                sanitizedIncomingCustName ?: currentDraft.customerName
            }
            val resolvedDraftCustPhone = if (skipCust) {
                null
            } else {
                optNullableStr("customerPhone") ?: currentDraft.customerPhone
            }

            val explicitModel = optNullableStr("model") ?: currentDraft.model
            val resolvedModel = explicitModel ?: if (effectiveActiveIntent in listOf("add_product", "add_stock")) {
                inferModelFromProductName(resolvedProductName)
            } else {
                null
            }

            VoicePendingDraft(
                activeIntent = effectiveActiveIntent,
                productId = resolvedProductId,
                productName = resolvedProductName,
                saleItems = mergedSaleItems,
                model = resolvedModel,
                color = optNullableStr("color") ?: currentDraft.color,
                ram = optNullableStr("ram") ?: currentDraft.ram,
                rom = optNullableStr("rom") ?: currentDraft.rom,
                entryDateKey = optNullableStr("entryDateKey") ?: currentDraft.entryDateKey,
                details = optNullableStr("details") ?: currentDraft.details,
                category = optNullableStr("category") ?: currentDraft.category,
                unit = optNullableStr("unit") ?: currentDraft.unit,
                quantity = scalarQty ?: currentDraft.quantity,
                purchasePrice = optNullableDouble("purchasePrice") ?: currentDraft.purchasePrice,
                sellingPrice = scalarSellPrice ?: currentDraft.sellingPrice,
                saleTotalAmount = itemsComputedTotal ?: scalarTotal ?: currentDraft.saleTotalAmount,
                paidAmount = optNullableDouble("paidAmount") ?: currentDraft.paidAmount,
                customerName = resolvedDraftCustName,
                customerPhone = resolvedDraftCustPhone,
                paymentMethod = optNullableStr("paymentMethod") ?: currentDraft.paymentMethod,
                expenseCategory = optNullableStr("expenseCategory") ?: currentDraft.expenseCategory,
                expenseAmount = optNullableDouble("expenseAmount") ?: currentDraft.expenseAmount,
                note = optNullableStr("note") ?: currentDraft.note,
                missingFields = missingList,
                skipCustomer = skipCust,
                skipPurchasePrice = skipBuyPrice,
                skipSpecs = skipAllSpecs
            )
        } else {
            VoicePendingDraft()
        }

        val finalReady = if (
            effectiveIntent in listOf("create_sale", "add_due") &&
            !nextDraft.skipCustomer &&
            nextDraft.customerName.isNullOrBlank()
        ) {
            false
        } else {
            ready
        }

        return VoiceAiDecision(
            transcript = transcript,
            intent = effectiveIntent,
            readyToExecute = finalReady,
            spokenReply = spokenReply,
            missingFields = missingList,
            navigateTarget = navigateTarget,
            openDialogTarget = openDialogTarget,
            draft = nextDraft
        )
    }

    private fun buildPrompt(
        userText: String,
        ctx: VoiceBusinessContext,
        draft: VoicePendingDraft,
        history: List<VoiceChatMessage>,
        isAudio: Boolean
    ): String {
        val draftItemsWords = draft.saleItems.joinToString(" ") { it.productName }
        val searchWords = (userText + " " + draft.productName.orEmpty() + " " + draftItemsWords)
            .lowercase()
            .split(Regex("[\\s,।]+"))
            .filter { it.length >= 2 }
        val includeProductDesc = draft.activeIntent in listOf("add_stock", "add_product", "create_sale") ||
            searchWords.any { it in listOf("model", "color", "ram", "rom", "মডেল", "কালার", "র‍্যাম", "রোম", "স্টক", "stock", "delete", "মুছে", "ডিলিট") }
        val rankedProducts = ctx.products
            .filter { it.sku != com.example.data.repository.HisabNexaRepository.SYSTEM_MANUAL_SALE_SKU }
            .sortedByDescending { p ->
                val pLower = p.name.lowercase()
                val matchScore = searchWords.count { w -> w in pLower }
                matchScore * 1000 + p.stockQuantity.toInt().coerceAtMost(999)
            }
        val productLimit = if (isAudio) 5 else 10
        val productsSnippet = rankedProducts.take(productLimit).joinToString("\n") { p ->
            val cost = if (ctx.canViewPurchasePrice && p.purchasePrice != null) "|buy=${p.purchasePrice.toInt()}" else ""
            val descPart = if (includeProductDesc && p.description.isNotBlank()) "|${p.description.take(40)}" else ""
            "${p.id}|${p.name}|${p.categoryName}|stk=${p.stockQuantity.toInt()} ${p.unit}|sell=${p.sellingPrice.toInt()}$cost$descPart"
        }.ifBlank { "(none)" }

        val custWords = (userText + " " + draft.customerName.orEmpty())
            .lowercase()
            .split(Regex("[\\s,।]+"))
            .filter { it.length >= 2 }
        val customerLimit = if (isAudio) 4 else 8
        val matchingCustomers = ctx.customers.filter { c ->
            val cLower = "${c.name} ${c.phone}".lowercase()
            custWords.any { w -> w in cLower }
        }
        val customersForPrompt = if (draft.activeIntent in listOf("create_sale", "add_due") && isAudio) {
            matchingCustomers
        } else {
            ctx.customers
        }
        val customersSnippet = customersForPrompt
            .sortedByDescending { c ->
                val cLower = "${c.name} ${c.phone}".lowercase()
                val matchScore = custWords.count { w -> w in cLower }
                matchScore * 100_000 + c.currentDue.toInt().coerceAtMost(99_999)
            }
            .take(customerLimit)
            .joinToString("\n") { c ->
                "${c.id}|${c.name}|${c.phone}|due=${c.currentDue.toInt()}"
            }.ifBlank { "(ask user for customer name & phone)" }

        val historyLimit = if (draft.activeIntent != "none") 2 else 1
        val historySnippet = history.takeLast(historyLimit).joinToString("\n") { msg ->
            "${if (msg.isUser) "U" else "A"}: ${msg.text.replace('\n', ' ').take(65)}"
        }.ifBlank { "(new)" }

        val profitPart = if (ctx.canViewProfit) " Profit=${CurrencyFormatter.bdt(ctx.todayProfitTotal)}." else ""
        val sellerInfo = buildString {
            append("shop=${ctx.businessName}")
            if (ctx.ownerName.isNotBlank()) append(", owner=${ctx.ownerName}")
        }

        val isHighSales = VoiceAiMood.isGreatSales(ctx.todaySalesCount, ctx.todaySalesTotal)
        val salesMoodTag = if (isHighSales) {
            "HAPPY_HIGH_SALES(todayCount=${ctx.todaySalesCount},todayTotal=${CurrencyFormatter.bdt(ctx.todaySalesTotal)})"
        } else {
            "NORMAL_CALM(todayCount=${ctx.todaySalesCount})"
        }
        val todayKey = com.example.core.util.DateUtils.todayKey()

        return buildString {
            appendLine("TODAY:$todayKey LANG:${ctx.languageCode} MODE:${if (isAudio) "VOICE" else "TEXT"} SALES_MOOD:$salesMoodTag SELLER_ACCOUNT(NOT_CUSTOMER): $sellerInfo")
            appendLine(
                "SNAPSHOT: Prods=${ctx.products.size} Stk=${ctx.totalStockQty.toInt()} " +
                    "Cost=${CurrencyFormatter.bdt(ctx.totalStockCostValue)} Retail=${CurrencyFormatter.bdt(ctx.totalStockSellingValue)} " +
                    "Due=${CurrencyFormatter.bdt(ctx.totalCustomerDue)} TodaySales=${CurrencyFormatter.bdt(ctx.todaySalesTotal)}(${ctx.todaySalesCount},Paid=${CurrencyFormatter.bdt(ctx.todayPaidTotal)},Due=${CurrencyFormatter.bdt(ctx.todayDueTotal)})$profitPart Exp=${CurrencyFormatter.bdt(ctx.todayExpenseTotal)}"
            )
            appendLine("TODAY SOLD: ${ctx.todaySoldItemsSummary.take(100)}")
            appendLine("TODAY STOCK: ${ctx.todayStockEntrySummary.take(100)}")
            appendLine("LOW STOCK: ${ctx.lowStockSummary.take(70)}")
            appendLine("PRODUCTS:\n$productsSnippet")
            appendLine("CUSTOMERS:\n$customersSnippet")
            if (draft.activeIntent != "none") {
                val draftItemsStr = if (draft.saleItems.isNotEmpty()) {
                    draft.saleItems.mapIndexed { idx, item ->
                        val pStr = item.unitPrice?.let { "@${it.toInt()}" } ?: "@?"
                        val idStr = item.productId?.let { "(id=$it)" } ?: ""
                        val specStr = listOfNotNull(item.ram, item.rom, item.color).joinToString("/").takeIf { it.isNotBlank() }?.let { "[$it]" } ?: ""
                        "#${idx + 1}:${item.productName}$idStr$specStr x${item.quantity}$pStr"
                    }.joinToString("; ")
                } else {
                    "none"
                }
                appendLine(
                    "DRAFT: activeIntent=${draft.activeIntent}, saleItems=[$draftItemsStr], productId=${draft.productId}, productName=${draft.productName}, " +
                        "cat=${draft.category}, model=${draft.model}, color=${draft.color}, ram=${draft.ram}, rom=${draft.rom}, date=${draft.entryDateKey}, skipSpecs=${draft.skipSpecs}, details=${draft.details}, " +
                        "qty=${draft.quantity}, buy=${draft.purchasePrice}, skipBuy=${draft.skipPurchasePrice}, sell=${draft.sellingPrice}, total=${draft.saleTotalAmount}, " +
                        "paid=${draft.paidAmount}, cust=${draft.customerName}, phone=${draft.customerPhone}, skipCust=${draft.skipCustomer}, " +
                        "method=${draft.paymentMethod}, expCat=${draft.expenseCategory}, expAmt=${draft.expenseAmount}"
                )
            } else {
                appendLine("DRAFT: none")
            }
            appendLine("HISTORY:\n$historySnippet")
            appendLine("INPUT: $userText")
        }
    }

    companion object {
        internal fun decodePartialJsonStringValue(buffer: CharSequence, fieldName: String): String? {
            val keyPattern = Regex("\"${Regex.escape(fieldName)}\"\\s*:\\s*\"")
            val match = keyPattern.find(buffer) ?: return null
            var i = match.range.last + 1
            val out = StringBuilder()
            while (i < buffer.length) {
                val ch = buffer[i]
                if (ch == '"') break
                if (ch == '\\') {
                    if (i + 1 >= buffer.length) break
                    val esc = buffer[i + 1]
                    when (esc) {
                        '"', '\\', '/' -> { out.append(esc); i += 2 }
                        'b' -> { out.append('\b'); i += 2 }
                        'f' -> { out.append('\u000C'); i += 2 }
                        'n' -> { out.append('\n'); i += 2 }
                        'r' -> { out.append('\r'); i += 2 }
                        't' -> { out.append('\t'); i += 2 }
                        'u' -> {
                            if (i + 5 >= buffer.length) break
                            val hex = buffer.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16) ?: break
                            out.append(code.toChar())
                            i += 6
                        }
                        else -> { out.append(esc); i += 2 }
                    }
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }

        fun isNetworkConnectionFailure(error: Throwable): Boolean {
            var cur: Throwable? = error
            while (cur != null) {
                if (cur is java.io.IOException || cur is java.net.ConnectException || cur is java.net.UnknownHostException) {
                    return true
                }
                val msg = cur.message.orEmpty().lowercase()
                if (
                    "unable to connect" in msg ||
                    "failed to connect" in msg ||
                    "unable to resolve" in msg ||
                    "connection" in msg ||
                    "network" in msg ||
                    "socket" in msg ||
                    "unavailable" in msg
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        fun isQuotaExceededFailure(error: Throwable): Boolean {
            var cur: Throwable? = error
            while (cur != null) {
                if (cur is QuotaExceededException) return true
                val msg = cur.message.orEmpty().lowercase()
                if (
                    "quota" in msg ||
                    "resource exhausted" in msg ||
                    "resource_exhausted" in msg ||
                    "rate limit" in msg ||
                    "too many requests" in msg ||
                    Regex("\\b429\\b").containsMatchIn(msg)
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        /**
         * Rejects an AI-supplied customerName if it matches the shop/owner account name
         * and the user did NOT actually speak that name in the current transcript.
         */
        internal fun sanitizeCustomerSlotForAccount(
            candidateName: String?,
            transcript: String,
            ownerName: String,
            businessName: String
        ): String? {
            val trimmed = candidateName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val normCand = normalizeItemName(trimmed)
            val normOwner = normalizeItemName(ownerName)
            val normBiz = normalizeItemName(businessName)
            val matchesAccountIdentity = (normOwner.isNotBlank() && (normCand == normOwner || (normCand.length >= 3 && normOwner.contains(normCand)))) ||
                (normBiz.isNotBlank() && (normCand == normBiz || (normCand.length >= 3 && normBiz.contains(normCand))))
            if (!matchesAccountIdentity) return trimmed

            val normTranscript = normalizeItemName(transcript)
            val spokenExplicitly = normTranscript.isNotBlank() && normTranscript.contains(normCand)
            return if (spokenExplicitly) trimmed else null
        }

        /**
         * Infers a clean model string from productName when the spoken product name already contains
         * model tokens (e.g. "iPhone 15 Pro", "Samsung Galaxy A55") so the user isn't re-asked for model.
         */
        internal fun inferModelFromProductName(productName: String?): String? {
            val clean = productName?.trim()?.takeIf { it.isNotBlank() } ?: return null
            if (normalizeItemName(clean) in GENERIC_PLACEHOLDER_NAMES) return null
            val knownBrands = listOf(
                "samsung", "xiaomi", "redmi", "poco", "vivo", "oppo", "realme",
                "oneplus", "iphone", "apple", "walton", "symphony", "tecno", "infinix",
                "itel", "nokia", "motorola", "google", "pixel", "honor", "huawei",
                "hp", "dell", "lenovo", "asus", "acer", "msi", "sony", "lg", "anker"
            )
            val tokens = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.size >= 2) {
                val firstLower = tokens.first().lowercase()
                if (firstLower in knownBrands) {
                    val remainder = tokens.drop(1).joinToString(" ").trim()
                    if (remainder.isNotBlank()) return remainder
                }
                return clean
            }
            // Single token: only treat as model if it contains a digit or model code (e.g. "A55", "S24")
            return if (clean.any { it.isDigit() }) clean else null
        }

        private val GENERIC_PLACEHOLDER_NAMES = setOf(
            "ফোন", "পণ্য", "প্রোডাক্ট", "জিনিস", "মোবাইল",
            "phone", "product", "item", "items", "phones", "mobile", "mobiles"
        )

        private fun normalizeItemName(raw: String): String =
            raw.trim().lowercase().replace(Regex("[\\s\\-_]+"), " ")

        /**
         * Strictly matches only exact normalized product names (never substring containment),
         * so distinct models like "iPhone 15" and "iPhone 15 Pro" or "Samsung A54" and "Samsung A54 5G"
         * are NEVER collapsed or merged into one line item.
         */
        internal fun isSameLineItem(a: VoiceSaleLineDraft, b: VoiceSaleLineDraft): Boolean {
            val na = normalizeItemName(a.productName)
            val nb = normalizeItemName(b.productName)
            if (na.isBlank() || nb.isBlank()) return false
            if (na in GENERIC_PLACEHOLDER_NAMES || nb in GENERIC_PLACEHOLDER_NAMES) return false
            return na == nb
        }

        internal fun mergeSaleDraftItems(
            currentDraft: VoicePendingDraft,
            effectiveActiveIntent: String,
            parsedSaleItems: List<VoiceSaleLineDraft>,
            scalarProdId: String? = null,
            scalarProdName: String? = null,
            scalarQty: Double? = null,
            scalarSellPrice: Double? = null,
            scalarTotal: Double? = null,
            scalarColor: String? = null,
            scalarRam: String? = null,
            scalarRom: String? = null,
            scalarSkipSpecs: Boolean = false
        ): List<VoiceSaleLineDraft> {
            if (effectiveActiveIntent != "create_sale") return emptyList()

            val prevSpecific = if (currentDraft.activeIntent == "create_sale") {
                currentDraft.saleItems.filterNot {
                    it.unitPrice == null && it.productId == null && normalizeItemName(it.productName) in GENERIC_PLACEHOLDER_NAMES
                }
            } else {
                emptyList()
            }

            fun mergeLineWithPrev(inc: VoiceSaleLineDraft, prev: VoiceSaleLineDraft?): VoiceSaleLineDraft =
                if (prev == null) inc
                else inc.copy(
                    productId = inc.productId ?: prev.productId,
                    unitPrice = inc.unitPrice ?: prev.unitPrice,
                    color = inc.color ?: prev.color,
                    ram = inc.ram ?: prev.ram,
                    rom = inc.rom ?: prev.rom,
                    skipSpecs = inc.skipSpecs || prev.skipSpecs || scalarSkipSpecs
                )

            val rawMergedSaleItems = when {
                parsedSaleItems.isNotEmpty() -> {
                    val cleanIncoming = parsedSaleItems.filterNot {
                        it.unitPrice == null && it.productId == null && normalizeItemName(it.productName) in GENERIC_PLACEHOLDER_NAMES
                    }
                    when {
                        cleanIncoming.isEmpty() -> if (prevSpecific.isNotEmpty()) prevSpecific else parsedSaleItems
                        prevSpecific.isEmpty() -> cleanIncoming
                        prevSpecific.all { prev -> cleanIncoming.any { inc -> isSameLineItem(prev, inc) } } -> {
                            cleanIncoming.map { inc -> mergeLineWithPrev(inc, prevSpecific.firstOrNull { isSameLineItem(it, inc) }) }
                        }
                        else -> {
                            val combined = prevSpecific.toMutableList()
                            cleanIncoming.forEach { inc ->
                                val matchIdx = combined.indexOfFirst { isSameLineItem(it, inc) }
                                if (matchIdx >= 0) {
                                    combined[matchIdx] = mergeLineWithPrev(inc, combined[matchIdx])
                                } else {
                                    combined.add(inc)
                                }
                            }
                            combined
                        }
                    }
                }
                !scalarProdName.isNullOrBlank() -> {
                    val qtyVal = scalarQty?.takeIf { it > 0.0 } ?: 1.0
                    val inferredUnitPrice = scalarSellPrice?.takeIf { it > 0.0 }
                        ?: scalarTotal?.takeIf { it > 0.0 && currentDraft.saleItems.isEmpty() }?.let { it / qtyVal }
                    val singleLine = VoiceSaleLineDraft(
                        productId = scalarProdId,
                        productName = scalarProdName,
                        quantity = qtyVal,
                        unitPrice = inferredUnitPrice,
                        color = scalarColor,
                        ram = scalarRam,
                        rom = scalarRom,
                        skipSpecs = scalarSkipSpecs
                    )
                    if (currentDraft.activeIntent == "create_sale" && prevSpecific.isNotEmpty()) {
                        val existsIdx = prevSpecific.indexOfFirst { isSameLineItem(it, singleLine) }
                        if (existsIdx >= 0) {
                            prevSpecific.toMutableList().apply {
                                this[existsIdx] = mergeLineWithPrev(singleLine, prevSpecific[existsIdx])
                            }
                        } else if (normalizeItemName(scalarProdName) in GENERIC_PLACEHOLDER_NAMES) {
                            prevSpecific
                        } else {
                            prevSpecific + singleLine
                        }
                    } else {
                        listOf(singleLine)
                    }
                }
                else -> {
                    val base = if (prevSpecific.isNotEmpty()) prevSpecific else currentDraft.saleItems
                    if (base.size == 1) {
                        val single = base.first()
                        val resolvedPrice = single.unitPrice
                            ?: scalarSellPrice?.takeIf { it > 0.0 }
                            ?: scalarTotal?.takeIf { it > 0.0 }?.div(single.quantity.coerceAtLeast(1.0))
                        listOf(
                            single.copy(
                                unitPrice = resolvedPrice?.let { CurrencyFormatter.round2(it) },
                                color = scalarColor ?: single.color,
                                ram = scalarRam ?: single.ram,
                                rom = scalarRom ?: single.rom,
                                skipSpecs = single.skipSpecs || scalarSkipSpecs
                            )
                        )
                    } else if (scalarSkipSpecs) {
                        base.map { it.copy(skipSpecs = true) }
                    } else {
                        base
                    }
                }
            }

            val hasPricedOrSpecific = rawMergedSaleItems.any {
                (it.unitPrice ?: 0.0) > 0.0 || normalizeItemName(it.productName) !in GENERIC_PLACEHOLDER_NAMES
            }
            return if (hasPricedOrSpecific) {
                rawMergedSaleItems.filterNot {
                    it.unitPrice == null && it.productId == null && normalizeItemName(it.productName) in GENERIC_PLACEHOLDER_NAMES
                }
            } else {
                rawMergedSaleItems
            }
        }
    }
}
