package com.vesper.assistant.core.phone_control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Core Accessibility Service enabling VESPER to read interactive screen trees,
 * capture vision fallback screenshots on Android 11+, and execute human-like taps,
 * gestures, scrolling, typing with IME Enter/search submit, and global navigation.
 */
class VesperAccessibilityService : AccessibilityService() {

    enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

    enum class GlobalKey { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _currentPackageName.value = pkg
        }
    }

    override fun onInterrupt() {
        // No continuous background speech/actions to interrupt here.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Extracts a compact JSON list of visible interactive UI nodes for the active foreground window.
     */
    fun dumpScreenTree(maxNodes: Int = MAX_TREE_NODES): String {
        val root = rootInActiveWindow ?: return JSONObject()
            .put("package", _currentPackageName.value)
            .put("nodeCount", 0)
            .put("nodes", JSONArray())
            .toString()

        val nodesJson = JSONArray()
        val rect = Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        while (queue.isNotEmpty() && nodesJson.length() < maxNodes) {
            val node = queue.removeFirst()
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
            val clickable = node.isClickable || node.isCheckable
            val editable = node.isEditable
            val scrollable = node.isScrollable

            val isInteresting = node.isVisibleToUser &&
                (clickable || editable || scrollable || text.isNotEmpty() || desc.isNotEmpty())

            if (isInteresting) {
                node.getBoundsInScreen(rect)
                if (rect.width() > 4 && rect.height() > 4) {
                    val obj = JSONObject()
                    if (text.isNotEmpty()) obj.put("text", text.take(80))
                    if (desc.isNotEmpty() && desc != text) obj.put("desc", desc.take(60))
                    if (resId.isNotEmpty()) obj.put("id", resId.take(40))
                    val shortClass = node.className?.toString()?.substringAfterLast(".").orEmpty()
                    if (shortClass.isNotEmpty()) obj.put("cls", shortClass)
                    if (clickable) obj.put("click", true)
                    if (editable) obj.put("edit", true)
                    if (scrollable) obj.put("scroll", true)
                    obj.put("x", rect.centerX())
                    obj.put("y", rect.centerY())
                    nodesJson.put(obj)
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }

        return JSONObject()
            .put("package", root.packageName?.toString() ?: _currentPackageName.value)
            .put("nodeCount", nodesJson.length())
            .put("nodes", nodesJson)
            .toString()
    }

    /**
     * Captures a compressed JPEG screenshot on Android 11+ (API 30+) for multimodal fallback
     * when the accessibility tree is sparse, unlabeled, or stuck.
     */
    suspend fun captureScreenBase64(maxWidth: Int = 720, quality: Int = 60): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val encoded = encodeScreenshotResult(screenshot, maxWidth, quality)
                            if (cont.isActive) cont.resume(encoded)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun encodeScreenshotResult(
        screenshot: ScreenshotResult,
        maxWidth: Int,
        quality: Int
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val hwBuffer = screenshot.hardwareBuffer
        return try {
            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace) ?: return null
            try {
                val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
                try {
                    val outputBitmap = if (swBitmap.width > maxWidth && maxWidth > 0) {
                        val scaledHeight = ((swBitmap.height.toFloat() / swBitmap.width.toFloat()) * maxWidth)
                            .toInt()
                            .coerceAtLeast(1)
                        Bitmap.createScaledBitmap(swBitmap, maxWidth, scaledHeight, true)
                    } else {
                        swBitmap
                    }
                    try {
                        val baos = ByteArrayOutputStream()
                        outputBitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(20, 95), baos)
                        Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    } finally {
                        if (outputBitmap !== swBitmap) outputBitmap.recycle()
                    }
                } finally {
                    swBitmap.recycle()
                }
            } finally {
                hwBitmap.recycle()
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                hwBuffer.close()
            } catch (_: Exception) {
                // Ignore buffer close failure
            }
        }
    }

    /**
     * Clicks the best matching node by text, content description, or resource ID.
     * Falls back to gesture tap at the node's center coordinates if ACTION_CLICK is rejected.
     */
    suspend fun clickByTextOrId(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return false
        val root = rootInActiveWindow ?: return false

        val matched = findBestNode(root) { node ->
            val t = node.text?.toString().orEmpty()
            val d = node.contentDescription?.toString().orEmpty()
            val id = node.viewIdResourceName?.substringAfterLast("/").orEmpty()
            t.equals(needle, ignoreCase = true) ||
                d.equals(needle, ignoreCase = true) ||
                id.equals(needle, ignoreCase = true)
        } ?: findBestNode(root) { node ->
            val t = node.text?.toString().orEmpty()
            val d = node.contentDescription?.toString().orEmpty()
            val id = node.viewIdResourceName?.substringAfterLast("/").orEmpty()
            t.contains(needle, ignoreCase = true) ||
                d.contains(needle, ignoreCase = true) ||
                id.contains(needle, ignoreCase = true)
        } ?: return false

        val clickTarget = findClickableAncestor(matched) ?: matched
        if (clickTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }

        val rect = Rect()
        clickTarget.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    suspend fun tapAt(x: Float, y: Float): Boolean {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSuspend(gesture)
    }

    suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 320L
    ): Boolean {
        val path = Path().apply {
            moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
            lineTo(x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 1200L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSuspend(gesture)
    }

    suspend fun scroll(direction: ScrollDirection): Boolean {
        val root = rootInActiveWindow
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        // Try native accessibility scroll on the first scrollable container when moving UP/DOWN
        if (root != null && (direction == ScrollDirection.DOWN || direction == ScrollDirection.UP)) {
            val scrollable = findBestNode(root) { it.isScrollable && it.isVisibleToUser }
            if (scrollable != null) {
                val action = if (direction == ScrollDirection.DOWN) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (scrollable.performAction(action)) return true
            }
        }

        // Gesture fallback
        return when (direction) {
            ScrollDirection.DOWN -> swipe(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f, 340L)
            ScrollDirection.UP -> swipe(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.72f, 340L)
            ScrollDirection.LEFT -> swipe(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f, 300L)
            ScrollDirection.RIGHT -> swipe(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f, 300L)
        }
    }

    /**
     * Enters text into the currently focused editable field (or the first editable field on screen).
     * When [submit] is true, triggers IME Enter on Android 11+ or falls back to clicking the
     * search/submit button or top autocomplete suggestion below the input box.
     */
    suspend fun typeText(
        text: String,
        clearFirst: Boolean = true,
        submit: Boolean = false
    ): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: findBestNode(root) { it.isEditable && it.isVisibleToUser }
            ?: return false

        val inputRect = Rect()
        target.getBoundsInScreen(inputRect)

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        var entered = false
        if (!clearFirst) {
            val existing = target.text?.toString().orEmpty()
            val combined = if (existing.isEmpty()) text else "$existing$text"
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined)
            }
            entered = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } else {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            entered = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

        if (!entered) {
            entered = try {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("vesper_input", text))
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (_: Exception) {
                false
            }
        }

        if (!entered) return false
        if (submit) {
            delay(180L)
            submitSearchOrEnter(target, inputRect)
        }
        return true
    }

    private suspend fun submitSearchOrEnter(
        originalTarget: AccessibilityNodeInfo,
        inputRect: Rect
    ) {
        val freshRoot = rootInActiveWindow
        val focusedInput = freshRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: originalTarget

        // 1. Native Android 11+ IME Enter / Search action on the focused input node
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focusedInput.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return
            }
        }

        val root = freshRoot ?: return

        // 2. Look for a visible Search / Go / Send / Submit button or icon (excluding the EditText itself)
        val submitButton = findBestNode(root) { node ->
            if (!node.isVisibleToUser || node.isEditable) return@findBestNode false
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds == inputRect) return@findBestNode false
            val isClickableOrAncestor = node.isClickable || findClickableAncestor(node) != null
            if (!isClickableOrAncestor) return@findBestNode false

            val resId = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()

            resId in SUBMIT_RESOURCE_IDS ||
                text in SUBMIT_LABELS ||
                desc in SUBMIT_LABELS
        }
        if (submitButton != null) {
            val clickable = findClickableAncestor(submitButton) ?: submitButton
            if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            val rect = Rect()
            clickable.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
                return
            }
        }

        // 3. Fallback: tap the top clickable autocomplete suggestion directly below the input bar
        val suggestions = collectMatchingNodes(root) { node ->
            if (!node.isVisibleToUser || node.isEditable || !node.isClickable) return@collectMatchingNodes false
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val belowInput = bounds.top in inputRect.bottom..(inputRect.bottom + 420)
            val rowLike = bounds.height() in 30..260 && bounds.width() > 80
            belowInput && rowLike && hasVisibleLabelOrChildText(node)
        }
        val topSuggestion = suggestions.minByOrNull { node ->
            Rect().also { node.getBoundsInScreen(it) }.top
        }
        if (topSuggestion != null) {
            if (!topSuggestion.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                val rect = Rect()
                topSuggestion.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
                }
            }
        }
    }

    private fun hasVisibleLabelOrChildText(node: AccessibilityNodeInfo): Boolean {
        if (!node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (!child.text.isNullOrBlank() || !child.contentDescription.isNullOrBlank()) return true
        }
        return false
    }

    fun performGlobal(key: GlobalKey): Boolean {
        val action = when (key) {
            GlobalKey.BACK -> GLOBAL_ACTION_BACK
            GlobalKey.HOME -> GLOBAL_ACTION_HOME
            GlobalKey.RECENTS -> GLOBAL_ACTION_RECENTS
            GlobalKey.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
            GlobalKey.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
        }
        return performGlobalAction(action)
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }

    private fun findBestNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 220) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisibleToUser && predicate(node)) {
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun collectMatchingNodes(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 220) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisibleToUser && predicate(node)) {
                matches += node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return matches
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    companion object {
        private const val MAX_TREE_NODES = 65

        private val SUBMIT_RESOURCE_IDS = setOf(
            "search_go_btn",
            "search_btn",
            "search_mag_icon",
            "send_button",
            "send_btn",
            "submit_button"
        )

        private val SUBMIT_LABELS = setOf(
            "search",
            "go",
            "send",
            "submit"
        )

        @Volatile
        var instance: VesperAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackageName = MutableStateFlow("")
        val currentPackageName: StateFlow<String> = _currentPackageName.asStateFlow()

        fun isServiceActive(): Boolean = instance != null && _isConnected.value
    }
}
