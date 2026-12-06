package expo.modules.deviceautomation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicReference

class DeviceActorAccessibilityService : AccessibilityService() {
  override fun onServiceConnected() {
    super.onServiceConnected()
    instance.set(this)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
  override fun onInterrupt() = Unit

  override fun onDestroy() {
    instance.compareAndSet(this, null)
    super.onDestroy()
  }

  fun snapshot(): Map<String, Any?> {
    val root = rootInActiveWindow ?: return mapOf("available" to false, "nodes" to emptyList<Any>())
    val nodes = mutableListOf<Map<String, Any?>>()
    collect(root, nodes, 0, "0")
    return mapOf(
      "available" to true,
      "packageName" to root.packageName?.toString(),
      "className" to root.className?.toString(),
      "windowId" to root.windowId,
      "nodes" to nodes,
    )
  }

  private fun collect(node: AccessibilityNodeInfo, out: MutableList<Map<String, Any?>>, depth: Int, path: String) {
    if (depth > 18 || out.size >= 300) return
    val rect = android.graphics.Rect()
    node.getBoundsInScreen(rect)
    val sensitive = node.isPassword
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
      collect(child, out, depth + 1, "$path.$i")
    }
  }

  fun performNodeAction(path: String, action: String, value: String?): Boolean {
    val parts = path.split(".").mapNotNull { it.toIntOrNull() }
    if (parts.isEmpty()) return false
    var node: AccessibilityNodeInfo = rootInActiveWindow ?: return false
    for (index in parts.drop(1)) {
      val child = node.getChild(index) ?: return false
      node = child
    }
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
  }

  fun gesture(x: Float, y: Float, endX: Float, endY: Float, durationMs: Long): Boolean {
    val path = Path().apply { moveTo(x, y); lineTo(endX, endY) }
    val gesture = GestureDescription.Builder()
      .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80, 2000)))
      .build()
    return dispatchGesture(gesture, null, null)
  }

  companion object {
    private val instance = AtomicReference<DeviceActorAccessibilityService?>(null)
    fun current() = instance.get()
  }
}
