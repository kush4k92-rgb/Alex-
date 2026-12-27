package com.vesper.assistant.core.phone_control

import android.content.Context
import com.vesper.assistant.core.chat_engine.ChatAttachment
import com.vesper.assistant.core.chat_engine.ChatEngine
import com.vesper.assistant.core.chat_engine.ChatMessage
import com.vesper.assistant.core.chat_engine.ChatRole
import com.vesper.assistant.core.config.ProviderRouter
import com.vesper.assistant.core.config.SavedProviderProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class PhoneControlOutcome(
    val handled: Boolean,
    val responseText: String,
    val needsPermissionsShortcut: Boolean = false
)

enum class ConnectivityTarget { WIFI, MOBILE_DATA, HOTSPOT }

data class ConnectivityCommand(
    val target: ConnectivityTarget,
    val turnOn: Boolean?
)

sealed interface PlannedStepAction {
    data class Tap(val query: String? = null, val x: Float? = null, val y: Float? = null, val reason: String = "") : PlannedStepAction
    data class Type(val text: String, val submit: Boolean = false, val reason: String = "") : PlannedStepAction
    data class Scroll(val direction: VesperAccessibilityService.ScrollDirection, val reason: String = "") : PlannedStepAction
    data object Back : PlannedStepAction
    data class Wait(val ms: Long = 800L) : PlannedStepAction
    data class Done(val summary: String) : PlannedStepAction
}

/**
 * Human-like Phone & App Control Engine:
 * - Recognizes fast direct device commands (open app, flashlight, brightness, volume, DND, alarm,
 *   notifications, call, SMS, and Android 10+ Wi-Fi/Mobile Data/Hotspot connectivity toggles).
 * - Executes multi-step in-app tasks (max 12 steps) with normalized screen hashing for stuck-loop
 *   & popup auto-recovery, IME enter/search submission, and Android 11+ screenshot vision fallback.
 * - Enforces mandatory Allow/Cancel confirmation before any sensitive or irreversible action while
 *   cleanly pausing & resuming active voice recognition around automation.
 */
class PhoneControlEngine(
    private val context: Context,
    private val chatEngine: ChatEngine = ChatEngine()
) {
    private val appContext = context.applicationContext

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    @Volatile
    private var stopRequested = false
    private var activeLoopJob: Job? = null

    init {
        VesperControlOverlayService.setOnStopRequested {
            stopCurrentTask()
        }
    }

    fun stopCurrentTask() {
        stopRequested = true
        activeLoopJob?.cancel()
        activeLoopJob = null
        chatEngine.cancelActive()
        VesperControlOverlayService.hide(appContext)
        _isRunning.value = false
    }

    /**
     * Checks if [userPrompt] requests a phone/app control action. If so, executes it safely
     * (fast tool or multi-step AI loop) and returns handled = true with a concise reply.
     */
    suspend fun tryHandleCommand(
        userPrompt: String,
        router: ProviderRouter,
        candidates: List<SavedProviderProfile>,
        resolveApiKey: (SavedProviderProfile) -> String,
        onAutomationPauseChanged: (Boolean) -> Unit = {}
    ): PhoneControlOutcome {
        val raw = userPrompt.trim()
        val lower = raw.lowercase(Locale.US)
        if (raw.isEmpty()) return PhoneControlOutcome(false, "")

        // 1. Check fast direct commands first (including connectivity & confirmation-gated call/SMS)
        parseAndRunFastCommand(raw, lower, onAutomationPauseChanged)?.let { return it }

        // 2. Check multi-step app automation intents (e.g., "Open YouTube and search lo-fi music")
        val multiStep = parseOpenAndAct(raw)
        if (multiStep != null) {
            return runMultiStepTask(
                appName = multiStep.first,
                goal = multiStep.second,
                router = router,
                candidates = candidates,
                resolveApiKey = resolveApiKey,
                onAutomationPauseChanged = onAutomationPauseChanged
            )
        }

        // 3. Plain "open <app>"
        val openAppMatch = Regex("""^(?:please\s+)?(?:open|launch|start)\s+([a-zA-Z0-9 .+\-]{2,36})$""", RegexOption.IGNORE_CASE)
            .find(raw)
        if (openAppMatch != null) {
            val targetApp = openAppMatch.groupValues[1].trim()
                .removeSuffix(" app").removeSuffix(" please").trim()
            if (targetApp.isNotEmpty() && targetApp.lowercase(Locale.US) !in NON_APP_WORDS) {
                VesperControlOverlayService.showStatus(appContext, "Opening $targetApp...")
                val result = PhoneControlTools.openApp(appContext, targetApp)
                delay(450L)
                VesperControlOverlayService.hide(appContext)
                return PhoneControlOutcome(true, result.message, result.missingPermission != null)
            }
        }

        return PhoneControlOutcome(false, "")
    }

    private suspend fun parseAndRunFastCommand(
        raw: String,
        lower: String,
        onAutomationPauseChanged: (Boolean) -> Unit
    ): PhoneControlOutcome? {
        // Connectivity toggles: Wi-Fi / Mobile Data / Hotspot
        parseConnectivityCommand(lower)?.let { cmd ->
            val a11yWillAct = VesperAccessibilityService.isServiceActive()
            if (a11yWillAct) onAutomationPauseChanged(true)
            return try {
                val res = when (cmd.target) {
                    ConnectivityTarget.WIFI -> PhoneControlTools.toggleWifi(appContext, cmd.turnOn)
                    ConnectivityTarget.MOBILE_DATA -> PhoneControlTools.toggleMobileData(appContext, cmd.turnOn)
                    ConnectivityTarget.HOTSPOT -> PhoneControlTools.toggleHotspot(appContext, cmd.turnOn)
                }
                PhoneControlOutcome(true, res.message, res.missingPermission != null)
            } finally {
                if (a11yWillAct) onAutomationPauseChanged(false)
            }
        }

        // Flashlight ON / OFF
        if (lower.contains("flashlight") || lower.contains("torch")) {
            val turnOn = lower.contains("on") || lower.contains("enable") || lower.contains("start")
            val turnOff = lower.contains("off") || lower.contains("disable") || lower.contains("stop")
            if (turnOn || turnOff) {
                val res = PhoneControlTools.toggleFlashlight(appContext, turnOn && !turnOff)
                return PhoneControlOutcome(true, res.message, res.missingPermission != null)
            }
        }

        // Brightness
        if (lower.contains("brightness")) {
            val pctMatch = Regex("""(\d{1,3})\s*%?""").find(lower)
            val pct = when {
                pctMatch != null -> pctMatch.groupValues[1].toInt()
                lower.contains("max") || lower.contains("full") -> 100
                lower.contains("half") || lower.contains("medium") -> 50
                lower.contains("low") || lower.contains("dim") || lower.contains("min") -> 15
                else -> return null
            }
            val res = PhoneControlTools.setBrightness(appContext, pct)
            return PhoneControlOutcome(true, res.message, res.missingPermission != null)
        }

        // Volume
        if (lower.contains("volume")) {
            val pctMatch = Regex("""(\d{1,3})\s*%?""").find(lower)
            val pct = when {
                pctMatch != null -> pctMatch.groupValues[1].toInt()
                lower.contains("max") || lower.contains("full") -> 100
                lower.contains("mute") || lower.contains("zero") -> 0
                lower.contains("half") || lower.contains("medium") -> 50
                lower.contains("low") -> 25
                else -> return null
            }
            val stream = when {
                lower.contains("alarm") -> "alarm"
                lower.contains("ring") -> "ring"
                lower.contains("call") -> "call"
                lower.contains("notification") -> "notification"
                else -> "media"
            }
            val res = PhoneControlTools.setVolume(appContext, stream, pct)
            return PhoneControlOutcome(true, res.message, res.missingPermission != null)
        }

        // DND / Silent / Vibrate / Ring
        if (lower.contains("do not disturb") || Regex("""\bdnd\b""").containsMatchIn(lower) ||
            lower.contains("silent mode") || lower.contains("vibrate mode") ||
            lower.contains("put phone on silent") || lower.contains("ring mode")
        ) {
            val mode = when {
                lower.contains("off") || lower.contains("disable") || lower.contains("ring mode") || lower.contains("normal") -> "normal"
                lower.contains("vibrate") -> "vibrate"
                lower.contains("silent") -> "silent"
                else -> "dnd"
            }
            val res = PhoneControlTools.setDndMode(appContext, mode)
            return PhoneControlOutcome(true, res.message, res.missingPermission != null)
        }

        // Set Alarm
        val alarmRegex = Regex("""alarm\s+(?:for|at)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE)
        alarmRegex.find(raw)?.let { m ->
            var hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            val amPm = m.groupValues[3].lowercase(Locale.US)
            if (amPm == "pm" && hour < 12) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            val res = PhoneControlTools.setAlarm(appContext, hour, minute, "")
            return PhoneControlOutcome(true, res.message, res.missingPermission != null)
        }

        // Read Notifications
        if (lower.contains("notification") && (lower.contains("read") || lower.contains("check") || lower.contains("show") || lower.contains("any") || lower.contains("my "))) {
            val filter = Regex("""from\s+([a-zA-Z0-9 ]+)""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.get(1)?.trim()
            val res = PhoneControlTools.getActiveNotifications(appContext, filter)
            return PhoneControlOutcome(true, res.message, res.missingPermission != null)
        }

        // Make Call (MANDATORY confirmation gate)
        val callMatch = Regex("""^(?:please\s+)?(?:call|dial|phone)\s+(.+)$""", RegexOption.IGNORE_CASE).find(raw)
        if (callMatch != null && !lower.contains("voice call")) {
            val targetRaw = callMatch.groupValues[1].trim()
            val (displayName, number) = PhoneControlTools.resolveContactNumber(appContext, targetRaw)
            if (number == null) {
                return PhoneControlOutcome(
                    handled = true,
                    responseText = "I couldn't resolve a phone number for \"$targetRaw\". Check Contacts permission or share the number directly.",
                    needsPermissionsShortcut = !PermissionManager.arePermissionsGranted(appContext, listOf(android.Manifest.permission.READ_CONTACTS))
                )
            }
            if (!PermissionManager.arePermissionsGranted(appContext, listOf(android.Manifest.permission.CALL_PHONE))) {
                return PhoneControlOutcome(
                    handled = true,
                    responseText = "Phone & Calls permission is off. Enable it in Settings → Custom App → Permissions to place calls.",
                    needsPermissionsShortcut = true
                )
            }
            onAutomationPauseChanged(true)
            return try {
                VesperControlOverlayService.showStatus(appContext, "Confirm call to $displayName...")
                val allowed = VesperControlOverlayService.requestConfirmation(
                    context = appContext,
                    title = "Place Phone Call?",
                    detail = "VESPER wants to call $displayName ($number)."
                )
                val result = if (allowed) {
                    PhoneControlTools.makeCall(appContext, number)
                } else {
                    ToolExecutionResult(false, "Call to $displayName cancelled.")
                }
                PhoneControlOutcome(true, result.message, result.missingPermission != null)
            } finally {
                VesperControlOverlayService.hide(appContext)
                onAutomationPauseChanged(false)
            }
        }

        // Send SMS (MANDATORY confirmation gate)
        val smsMatch = Regex(
            """^(?:please\s+)?(?:send\s+(?:an?\s+)?sms|text|message)\s+(?:to\s+)?(.+?)\s+(?:saying|that|:|-)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(raw)
        if (smsMatch != null && !lower.contains("whatsapp")) {
            val recipientRaw = smsMatch.groupValues[1].trim()
            val body = smsMatch.groupValues[2].trim()
            val (displayName, number) = PhoneControlTools.resolveContactNumber(appContext, recipientRaw)
            if (number == null) {
                return PhoneControlOutcome(
                    handled = true,
                    responseText = "I couldn't find a phone number for \"$recipientRaw\". Enable Contacts permission or include the number.",
                    needsPermissionsShortcut = !PermissionManager.arePermissionsGranted(appContext, listOf(android.Manifest.permission.READ_CONTACTS))
                )
            }
            if (!PermissionManager.arePermissionsGranted(appContext, listOf(android.Manifest.permission.SEND_SMS))) {
                return PhoneControlOutcome(
                    handled = true,
                    responseText = "SMS Messages permission is off. Enable it in Settings → Custom App → Permissions to send texts.",
                    needsPermissionsShortcut = true
                )
            }
            onAutomationPauseChanged(true)
            return try {
                VesperControlOverlayService.showStatus(appContext, "Confirm SMS to $displayName...")
                val allowed = VesperControlOverlayService.requestConfirmation(
                    context = appContext,
                    title = "Send Text Message?",
                    detail = "To: $displayName ($number)\nMessage: \"$body\""
                )
                val result = if (allowed) {
                    PhoneControlTools.sendSms(appContext, number, body)
                } else {
                    ToolExecutionResult(false, "SMS to $displayName cancelled.")
                }
                PhoneControlOutcome(true, result.message, result.missingPermission != null)
            } finally {
                VesperControlOverlayService.hide(appContext)
                onAutomationPauseChanged(false)
            }
        }

        return null
    }

    private suspend fun runMultiStepTask(
        appName: String,
        goal: String,
        router: ProviderRouter,
        candidates: List<SavedProviderProfile>,
        resolveApiKey: (SavedProviderProfile) -> String,
        onAutomationPauseChanged: (Boolean) -> Unit
    ): PhoneControlOutcome {
        if (!PermissionManager.isAccessibilityEnabled(appContext)) {
            return PhoneControlOutcome(
                handled = true,
                responseText = "Accessibility Service is off. Enable it in Settings → Custom App → Permissions so I can operate $appName for you.",
                needsPermissionsShortcut = true
            )
        }
        val a11y = VesperAccessibilityService.instance
            ?: return PhoneControlOutcome(
                handled = true,
                responseText = "Accessibility Service isn't connected yet. Toggle it in Settings → Custom App → Permissions.",
                needsPermissionsShortcut = true
            )
        if (candidates.isEmpty()) {
            return PhoneControlOutcome(
                handled = true,
                responseText = "Add and enable an AI provider in AI Provider before running multi-step app automation."
            )
        }

        stopRequested = false
        _isRunning.value = true
        onAutomationPauseChanged(true)
        val historyLog = mutableListOf<String>()
        var lastScreenHash = ""
        var consecutiveSameScreenCount = 0
        var lastActionFailed = false

        return try {
            coroutineScope {
                activeLoopJob = launch { }
                VesperControlOverlayService.showStatus(appContext, "Opening $appName...")
                val launchResult = PhoneControlTools.openApp(appContext, appName)
                if (!launchResult.success) {
                    return@coroutineScope PhoneControlOutcome(true, launchResult.message)
                }
                delay(1_100L)

                for (step in 1..MAX_STEPS) {
                    if (stopRequested) {
                        return@coroutineScope PhoneControlOutcome(true, "Stopped phone control task.")
                    }

                    VesperControlOverlayService.showStatus(appContext, "Step $step/$MAX_STEPS • Reading screen...")
                    val screenJson = a11y.dumpScreenTree()
                    val currentHash = computeScreenHash(screenJson)
                    if (currentHash == lastScreenHash) {
                        consecutiveSameScreenCount++
                    } else {
                        consecutiveSameScreenCount = 0
                        lastScreenHash = currentHash
                    }

                    // Stuck-loop & blocker popup auto-recovery
                    if (consecutiveSameScreenCount >= 2 || (lastActionFailed && consecutiveSameScreenCount >= 1)) {
                        var dismissedPopup: String? = null
                        for (label in BLOCKER_DISMISS_LABELS) {
                            if (a11y.clickByTextOrId(label)) {
                                dismissedPopup = label
                                break
                            }
                        }
                        if (dismissedPopup != null) {
                            VesperControlOverlayService.showStatus(appContext, "Dismissed \"$dismissedPopup\"...")
                            historyLog += "Step $step: auto-dismissed popup \"$dismissedPopup\""
                            lastActionFailed = false
                            delay(750L)
                            continue
                        }
                        if (consecutiveSameScreenCount >= 3 || lastActionFailed) {
                            VesperControlOverlayService.showStatus(appContext, "Recovering screen...")
                            a11y.performGlobal(VesperAccessibilityService.GlobalKey.BACK)
                            historyLog += "Step $step: auto-back stuck recovery"
                            lastActionFailed = false
                            delay(750L)
                            continue
                        }
                    }

                    // Screenshot vision fallback when tree is sparse/unlabeled or stuck >= 2 steps
                    val needsVision = isScreenSparseOrUnlabeled(screenJson) || consecutiveSameScreenCount >= 2
                    val screenshotAttachment = if (needsVision) {
                        VesperControlOverlayService.showStatus(appContext, "Step $step/$MAX_STEPS • Analyzing visual screen...")
                        a11y.captureScreenBase64(maxWidth = 720, quality = 60)?.let { b64 ->
                            ChatAttachment(
                                uriString = "screen://capture",
                                displayName = "screen.jpg",
                                mimeType = "image/jpeg",
                                base64Data = b64
                            )
                        }
                    } else {
                        null
                    }

                    val action = askAiForNextStep(
                        goal = goal,
                        screenJson = screenJson,
                        step = step,
                        historyLog = historyLog,
                        stuckRepeatCount = consecutiveSameScreenCount,
                        screenshotAttachment = screenshotAttachment,
                        router = router,
                        candidates = candidates,
                        resolveApiKey = resolveApiKey
                    ) ?: return@coroutineScope PhoneControlOutcome(
                        true,
                        "Couldn't decide the next step safely inside $appName."
                    )

                    if (stopRequested) {
                        return@coroutineScope PhoneControlOutcome(true, "Stopped phone control task.")
                    }

                    // Mandatory safety confirmation gate for sensitive/irreversible UI actions
                    val actionTextForCheck = when (action) {
                        is PlannedStepAction.Tap -> "${action.query.orEmpty()} ${action.reason}"
                        is PlannedStepAction.Type -> "${action.text} ${action.reason}"
                        else -> ""
                    }
                    if (requiresConfirmation(actionTextForCheck, screenJson)) {
                        val detail = when (action) {
                            is PlannedStepAction.Tap -> "Tap \"${action.query ?: "screen element"}\" inside $appName.\n${action.reason}".trim()
                            is PlannedStepAction.Type -> "Type \"${action.text.take(120)}\" inside $appName.\n${action.reason}".trim()
                            else -> "Perform sensitive action inside $appName."
                        }
                        VesperControlOverlayService.showStatus(appContext, "Waiting for confirmation...")
                        val allowed = VesperControlOverlayService.requestConfirmation(
                            context = appContext,
                            title = "Confirm Sensitive Action",
                            detail = detail
                        )
                        if (!allowed) {
                            return@coroutineScope PhoneControlOutcome(true, "Action cancelled for safety.")
                        }
                    }

                    when (action) {
                        is PlannedStepAction.Tap -> {
                            val label = action.query?.takeIf { it.isNotBlank() } ?: "screen point"
                            VesperControlOverlayService.showStatus(appContext, "Tapping $label...")
                            val ok = if (!action.query.isNullOrBlank()) {
                                a11y.clickByTextOrId(action.query)
                            } else if (action.x != null && action.y != null) {
                                a11y.tapAt(action.x, action.y)
                            } else false
                            lastActionFailed = !ok
                            historyLog += "Step $step: tap($label) -> ${if (ok) "ok" else "not found"}"
                        }
                        is PlannedStepAction.Type -> {
                            VesperControlOverlayService.showStatus(
                                appContext,
                                if (action.submit) "Typing & searching..." else "Typing text..."
                            )
                            val ok = a11y.typeText(action.text, clearFirst = true, submit = action.submit)
                            lastActionFailed = !ok
                            historyLog += "Step $step: type(\"${action.text.take(40)}\", submit=${action.submit}) -> ${if (ok) "ok" else "failed"}"
                        }
                        is PlannedStepAction.Scroll -> {
                            VesperControlOverlayService.showStatus(appContext, "Scrolling ${action.direction.name.lowercase()}...")
                            val ok = a11y.scroll(action.direction)
                            lastActionFailed = !ok
                            historyLog += "Step $step: scroll(${action.direction}) -> ${if (ok) "ok" else "failed"}"
                        }
                        is PlannedStepAction.Back -> {
                            VesperControlOverlayService.showStatus(appContext, "Going back...")
                            val ok = a11y.performGlobal(VesperAccessibilityService.GlobalKey.BACK)
                            lastActionFailed = !ok
                            historyLog += "Step $step: back"
                        }
                        is PlannedStepAction.Wait -> {
                            VesperControlOverlayService.showStatus(appContext, "Waiting...")
                            delay(action.ms.coerceIn(300L, 2_000L))
                            lastActionFailed = false
                            historyLog += "Step $step: wait"
                        }
                        is PlannedStepAction.Done -> {
                            return@coroutineScope PhoneControlOutcome(
                                handled = true,
                                responseText = action.summary.ifBlank { "Completed task in $appName." }
                            )
                        }
                    }

                    delay(850L)
                }

                PhoneControlOutcome(true, "Reached max $MAX_STEPS steps in $appName. Please review the screen.")
            }
        } catch (_: CancellationException) {
            PhoneControlOutcome(true, "Stopped phone control task.")
        } catch (e: Exception) {
            PhoneControlOutcome(true, "Phone control paused: ${e.message ?: "unexpected error"}")
        } finally {
            _isRunning.value = false
            activeLoopJob = null
            VesperControlOverlayService.hide(appContext)
            onAutomationPauseChanged(false)
        }
    }

    private suspend fun askAiForNextStep(
        goal: String,
        screenJson: String,
        step: Int,
        historyLog: List<String>,
        stuckRepeatCount: Int,
        screenshotAttachment: ChatAttachment?,
        router: ProviderRouter,
        candidates: List<SavedProviderProfile>,
        resolveApiKey: (SavedProviderProfile) -> String
    ): PlannedStepAction? {
        val systemPrompt = """
            You are VESPER's Android screen automation planner.
            Return EXACTLY ONE valid JSON object (no markdown, no explanation) choosing the single next atomic action.
            Allowed JSON shapes:
            {"action":"tap","query":"visible text or id","reason":"short reason"}
            {"action":"tap","x":540,"y":1200,"reason":"short reason"}
            {"action":"type","text":"text to enter","submit":true,"reason":"short reason"}
            {"action":"scroll","direction":"down|up|left|right","reason":"short reason"}
            {"action":"back"}
            {"action":"wait","ms":700}
            {"action":"done","summary":"short result for user"}
            Use "submit":true when typing into a search box or chat input that should submit immediately.
            If a screenshot is attached, use visual coordinates (tap x,y) if node labels are missing.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("GOAL: $goal")
            appendLine("STEP: $step of $MAX_STEPS")
            if (stuckRepeatCount >= 2) {
                appendLine("WARNING: Screen did not change for $stuckRepeatCount consecutive steps! Choose a completely different element, dismiss any popup, scroll, use submit=true, or go back.")
            }
            if (historyLog.isNotEmpty()) {
                appendLine("RECENT ACTIONS:")
                historyLog.takeLast(5).forEach { appendLine("- $it") }
            }
            appendLine("CURRENT SCREEN JSON:")
            appendLine(screenJson.take(4500))
        }

        val buffer = StringBuilder()
        chatEngine.streamWithFailover(
            router = router,
            candidates = candidates,
            resolveApiKey = resolveApiKey,
            systemInstruction = systemPrompt,
            history = listOf(ChatMessage(role = ChatRole.USER, text = userPrompt)),
            attachment = screenshotAttachment
        ).collect { chunk -> buffer.append(chunk) }

        return parsePlannedActionJson(buffer.toString())
    }

    companion object {
        const val MAX_STEPS = 12

        private val NON_APP_WORDS = setOf(
            "discussion", "topic", "conversation", "mind", "door", "window", "question", "file"
        )

        private val BLOCKER_DISMISS_LABELS = listOf(
            "Not now", "No thanks", "Skip", "Dismiss", "Close", "Cancel", "Later"
        )

        private val SENSITIVE_KEYWORDS = listOf(
            "send", "pay", "payment", "upi", "transfer", "checkout", "buy", "order",
            "purchase", "delete", "remove", "uninstall", "erase", "reset", "confirm order",
            "call", "dial", "post", "publish", "email"
        )

        private val PAYMENT_SCREEN_KEYWORDS = listOf(
            "upi pin", "enter pin", "pay now", "proceed to pay", "bank account", "card number", "cvv"
        )

        fun parseOpenAndAct(raw: String): Pair<String, String>? {
            val match = Regex(
                """^(?:please\s+)?(?:open|launch)\s+([a-zA-Z0-9 ]{2,24}?)\s+(?:and|then|to)\s+(.+)$""",
                RegexOption.IGNORE_CASE
            ).find(raw.trim()) ?: return null
            val app = match.groupValues[1].trim()
            val rest = match.groupValues[2].trim()
            if (app.isEmpty() || rest.isEmpty()) return null
            return app to "In $app: $rest"
        }

        fun parseConnectivityCommand(lower: String): ConnectivityCommand? {
            val hasActionVerb = Regex("""\b(turn|switch|toggle|enable|disable|activate|deactivate|connect|disconnect|open)\b""")
                .containsMatchIn(lower)
            val isShorthandOnOff = Regex("""\b(wifi|wi-fi|hotspot|mobile data|cellular data)\s+(on|off)\b""")
                .containsMatchIn(lower)
            if (!hasActionVerb && !isShorthandOnOff) return null

            val target = when {
                lower.contains("hotspot") || lower.contains("tethering") -> ConnectivityTarget.HOTSPOT
                lower.contains("mobile data") || lower.contains("cellular data") ||
                    lower.contains("5g data") || lower.contains("4g data") -> ConnectivityTarget.MOBILE_DATA
                lower.contains("wi-fi") || lower.contains("wifi") -> ConnectivityTarget.WIFI
                else -> return null
            }

            val wantsOn = Regex("""\b(on|enable|activate|start|connect)\b""").containsMatchIn(lower)
            val wantsOff = Regex("""\b(off|disable|deactivate|stop|disconnect)\b""").containsMatchIn(lower)
            val turnOn = when {
                wantsOn && !wantsOff -> true
                wantsOff && !wantsOn -> false
                else -> null
            }
            return ConnectivityCommand(target = target, turnOn = turnOn)
        }

        /**
         * Produces a deterministic normalized SHA-256 fingerprint of the foreground screen's UI nodes
         * so the multi-step planner can detect stuck loops cleanly.
         */
        fun computeScreenHash(screenJson: String): String {
            val canonical = try {
                val root = JSONObject(screenJson)
                val pkg = root.optString("package")
                val nodes = root.optJSONArray("nodes")
                val sb = StringBuilder(pkg).append('|')
                if (nodes != null) {
                    val limit = minOf(nodes.length(), 45)
                    for (i in 0 until limit) {
                        val n = nodes.optJSONObject(i) ?: continue
                        sb.append(n.optString("text")).append(':')
                            .append(n.optString("desc")).append(':')
                            .append(n.optString("id")).append(':')
                            .append(n.optString("cls")).append(':')
                            .append(n.optBoolean("click", false)).append(':')
                            .append(n.optBoolean("edit", false)).append(';')
                    }
                }
                sb.toString()
            } catch (_: Exception) {
                screenJson.trim()
            }

            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        /**
         * Returns true when the foreground screen has fewer than 3 interactive nodes OR
         * at least 75% of clickable nodes lack both visible text and contentDescription.
         */
        fun isScreenSparseOrUnlabeled(screenJson: String): Boolean {
            return try {
                val root = JSONObject(screenJson)
                val nodes = root.optJSONArray("nodes") ?: return true
                if (nodes.length() < 3) return true

                var clickableCount = 0
                var unlabeledClickableCount = 0
                for (i in 0 until nodes.length()) {
                    val n = nodes.optJSONObject(i) ?: continue
                    if (n.optBoolean("click", false)) {
                        clickableCount++
                        val text = n.optString("text").trim()
                        val desc = n.optString("desc").trim()
                        if (text.isEmpty() && desc.isEmpty()) {
                            unlabeledClickableCount++
                        }
                    }
                }
                clickableCount > 0 && (unlabeledClickableCount * 4 >= clickableCount * 3)
            } catch (_: Exception) {
                true
            }
        }

        /**
         * Mandatory safety guardrail: returns true for any sensitive or irreversible action
         * (messages, emails, payments/UPI, deletes, calls, or critical settings).
         */
        fun requiresConfirmation(actionDescription: String, screenSnapshot: String = ""): Boolean {
            val actionLower = actionDescription.lowercase(Locale.US)
            if (SENSITIVE_KEYWORDS.any { actionLower.contains(it) }) return true
            val screenLower = screenSnapshot.lowercase(Locale.US)
            return PAYMENT_SCREEN_KEYWORDS.any { screenLower.contains(it) }
        }

        fun parsePlannedActionJson(rawReply: String): PlannedStepAction? {
            val start = rawReply.indexOf('{')
            val end = rawReply.lastIndexOf('}')
            if (start == -1 || end <= start) return null
            val jsonSlice = rawReply.substring(start, end + 1)
            return try {
                val obj = JSONObject(jsonSlice)
                when (obj.optString("action").lowercase(Locale.US)) {
                    "tap", "click" -> PlannedStepAction.Tap(
                        query = obj.optString("query").takeIf { it.isNotBlank() },
                        x = if (obj.has("x")) obj.optDouble("x").toFloat() else null,
                        y = if (obj.has("y")) obj.optDouble("y").toFloat() else null,
                        reason = obj.optString("reason")
                    )
                    "type", "input" -> PlannedStepAction.Type(
                        text = obj.optString("text"),
                        submit = obj.optBoolean("submit", false),
                        reason = obj.optString("reason")
                    )
                    "scroll" -> {
                        val dir = when (obj.optString("direction").lowercase(Locale.US)) {
                            "up" -> VesperAccessibilityService.ScrollDirection.UP
                            "left" -> VesperAccessibilityService.ScrollDirection.LEFT
                            "right" -> VesperAccessibilityService.ScrollDirection.RIGHT
                            else -> VesperAccessibilityService.ScrollDirection.DOWN
                        }
                        PlannedStepAction.Scroll(dir, obj.optString("reason"))
                    }
                    "back" -> PlannedStepAction.Back
                    "wait" -> PlannedStepAction.Wait(obj.optLong("ms", 700L))
                    "done" -> PlannedStepAction.Done(obj.optString("summary", "Done."))
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
