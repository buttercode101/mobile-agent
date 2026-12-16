package expo.modules.deviceautomation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class SensitiveBoundsSnapshot(
  val treeVersion: Long,
  val bounds: List<Rect>,
)

class DeviceActorAccessibilityService : AccessibilityService() {
  override fun onServiceConnected() {
    super.onServiceConnected()
    instance.set(this)
    treeRevision.incrementAndGet()
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) { treeRevision.incrementAndGet() }
  override fun onInterrupt() = Unit

  override fun onDestroy() {
    treeRevision.incrementAndGet()
    instance.compareAndSet(this, null)
    super.onDestroy()
  }

  fun snapshot(): Map<String, Any?> {
    val revision = treeRevision.get()
    val root = rootInActiveWindow ?: return mapOf("available" to false, "nodes" to emptyList<Any>())
    try {
      val nodes = mutableListOf<Map<String, Any?>>()
      collect(root, nodes, 0, "0", false)
      if (revision != treeRevision.get()) return mapOf("available" to false, "stale" to true, "nodes" to emptyList<Any>())
      return mapOf(
        "available" to true,
        "treeVersion" to revision,
        "packageName" to root.packageName?.toString(),
        "className" to root.className?.toString(),
        "windowId" to root.windowId,
        "nodes" to nodes,
      )
    } finally {
      root.recycle()
    }
  }

  /**
   * Capture the sensitive-node bounds for one screenshot request.
   * A null result means the active accessibility tree was unavailable or changed
   * while it was inspected; callers must not return an unredacted screenshot.
   */
  fun sensitiveBoundsSnapshot(): SensitiveBoundsSnapshot? {
    val revision = treeRevision.get()
    val root = rootInActiveWindow ?: return null
    try {
      val bounds = mutableListOf<Rect>()
      collectSensitiveBounds(root, bounds, 0)
      if (revision != treeRevision.get()) return null
      return SensitiveBoundsSnapshot(revision, bounds)
    } finally {
      root.recycle()
    }
  }

  fun currentTreeVersion(): Long = treeRevision.get()

  private fun collect(
    node: AccessibilityNodeInfo,
    out: MutableList<Map<String, Any?>>,
    depth: Int,
    path: String,
    ancestorSensitive: Boolean,
  ) {
    if (depth > 18 || out.size >= 300 || !node.isVisibleToUser) return
    val sensitive = ancestorSensitive || isSensitiveNode(node)
    val rect = Rect()
    node.getBoundsInScreen(rect)
    out.add(mapOf(
      "id" to path,
      "text" to if (sensitive) null else node.text?.toString()?.take(500),
      "description" to if (sensitive) null else node.contentDescription?.toString()?.take(300),
      "sensitive" to sensitive,
      "visibleToUser" to node.isVisibleToUser,
      "viewId" to node.viewIdResourceName,
      "className" to node.className?.toString(),
      "clickable" to node.isClickable,
      "editable" to node.isEditable,
      "scrollable" to node.isScrollable,
      "enabled" to node.isEnabled,
      "focused" to node.isFocused,
      "bounds" to mapOf("left" to rect.left, "top" to rect.top, "right" to rect.right, "bottom" to rect.bottom),
    ))
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      try {
        collect(child, out, depth + 1, "$path.$i", sensitive)
      } finally {
        child.recycle()
      }
    }
  }

  private fun collectSensitiveBounds(node: AccessibilityNodeInfo, out: MutableList<Rect>, depth: Int) {
    if (depth > 18 || out.size >= 300 || !node.isVisibleToUser) return
    if (isSensitiveNode(node)) {
      val rect = Rect()
      node.getBoundsInScreen(rect)
      if (!rect.isEmpty) out.add(Rect(rect))
      // The parent region covers any descendant text or controls as well.
      return
    }
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      try {
        collectSensitiveBounds(child, out, depth + 1)
      } finally {
        child.recycle()
      }
    }
  }

  /** Android 14+ exposes an explicit sensitivity flag for non-password private fields. */
  private fun isSensitiveNode(node: AccessibilityNodeInfo): Boolean {
    return node.isPassword || (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && node.isAccessibilityDataSensitive()
    )
  }

  fun performNodeAction(path: String, expectedTreeVersion: Long, action: String, value: String?): Boolean {
    if (treeRevision.get() != expectedTreeVersion) return false
    val parts = path.split(".").map { it.toIntOrNull() ?: return false }
    if (parts.isEmpty() || parts.size > 19 || parts.first() != 0 || parts.any { it < 0 }) return false
    val root = rootInActiveWindow ?: return false
    val acquired = mutableListOf(root)
    try {
      var node = root
      for (index in parts.drop(1)) {
        val child = node.getChild(index) ?: return false
        acquired.add(child)
        node = child
      }
      if (treeRevision.get() != expectedTreeVersion || !node.isVisibleToUser || !node.isEnabled) return false
      if (action == "setText" && (!node.isEditable || acquired.any { isSensitiveNode(it) } || (value?.length ?: 0) > 5000)) return false
      return when (action) {
        "click" -> node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        "focus" -> node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        "setText" -> {
          val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value.orEmpty()) }
          node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
        "scrollForward" -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        "scrollBackward" -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        "longClick" -> node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        else -> false
      }
    } finally {
      acquired.asReversed().forEach { it.recycle() }
    }
  }

  fun gesture(x: Float, y: Float, endX: Float, endY: Float, durationMs: Long, expectedTreeVersion: Long): Boolean {
    if (treeRevision.get() != expectedTreeVersion) return false
    val metrics = resources.displayMetrics
    if (listOf(x, y, endX, endY).any { !it.isFinite() }) return false
    if (x !in 0f..metrics.widthPixels.toFloat() || endX !in 0f..metrics.widthPixels.toFloat() || y !in 0f..metrics.heightPixels.toFloat() || endY !in 0f..metrics.heightPixels.toFloat()) return false
    val path = Path().apply { moveTo(x, y); lineTo(endX, endY) }
    val gesture = GestureDescription.Builder()
      .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80, 2000)))
      .build()
    return dispatchGesture(gesture, null, null)
  }

  companion object {
    private val instance = AtomicReference<DeviceActorAccessibilityService?>(null)
    private val treeRevision = AtomicLong(0)
    fun current() = instance.get()
  }
}
