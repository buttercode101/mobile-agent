package expo.modules.deviceautomation

import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class DeviceAutomationModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("DeviceAutomation")

    AsyncFunction("isServiceEnabled") {
      val context = appContext.reactContext ?: return@AsyncFunction false
      val manager = context.getSystemService(AccessibilityManager::class.java)
      manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo.serviceInfo.name == DeviceActorAccessibilityService::class.java.name }
    }

    AsyncFunction("openAccessibilitySettings") {
      val context = appContext.currentActivity ?: appContext.reactContext ?: return@AsyncFunction
      context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    AsyncFunction("getScreenTree") {
      DeviceActorAccessibilityService.current()?.snapshot()
        ?: mapOf("available" to false, "nodes" to emptyList<Any>())
    }

    AsyncFunction("performNodeAction") { nodePath: String, treeVersion: Double, action: String, value: String? ->
      val allowed = setOf("click", "focus", "setText", "scrollForward", "scrollBackward", "longClick")
      if (action !in allowed) return@AsyncFunction false
      DeviceActorAccessibilityService.current()?.performNodeAction(nodePath, treeVersion.toLong(), action, value) ?: false
    }

    AsyncFunction("performGesture") { x: Double, y: Double, endX: Double, endY: Double, durationMs: Double, treeVersion: Double ->
      DeviceActorAccessibilityService.current()?.gesture(x.toFloat(), y.toFloat(), endX.toFloat(), endY.toFloat(), durationMs.toLong(), treeVersion.toLong()) ?: false
    }

    AsyncFunction("performGlobalAction") { action: String ->
      val value = when (action) {
        "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
        "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
        "recents" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
        "notifications" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        "quickSettings" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        else -> return@AsyncFunction false
      }
      DeviceActorAccessibilityService.current()?.performGlobalAction(value) ?: false
    }
  }
}
