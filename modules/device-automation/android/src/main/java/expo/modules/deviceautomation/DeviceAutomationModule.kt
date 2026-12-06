package expo.modules.deviceautomation

import android.content.Intent
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import androidx.core.content.ContextCompat
import android.view.accessibility.AccessibilityManager
import expo.modules.kotlin.Promise
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class DeviceAutomationModule : Module() {
  private var screenCapturePromise: Promise? = null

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

    AsyncFunction("requestScreenCapture") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null || DeviceScreenCaptureService.active || screenCapturePromise != null) {
        promise.resolve(DeviceScreenCaptureService.active)
        return@AsyncFunction
      }
      screenCapturePromise = promise
      val manager = activity.getSystemService(MediaProjectionManager::class.java)
      activity.startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_CAPTURE_REQUEST)
    }.runOnQueue(Queues.MAIN)

    OnActivityResult { activity, payload ->
      if (payload.requestCode != SCREEN_CAPTURE_REQUEST) return@OnActivityResult
      val promise = screenCapturePromise
      screenCapturePromise = null
      val data = payload.data
      if (payload.resultCode == android.app.Activity.RESULT_OK && data != null) {
        val serviceIntent = Intent(activity, DeviceScreenCaptureService::class.java).apply {
          action = DeviceScreenCaptureService.ACTION_START
          putExtra(DeviceScreenCaptureService.EXTRA_RESULT_CODE, payload.resultCode)
          putExtra(DeviceScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        try {
          ContextCompat.startForegroundService(activity, serviceIntent)
          promise?.resolve(true)
        } catch (_: Exception) {
          promise?.resolve(false)
        }
      } else {
        promise?.resolve(false)
      }
    }

    AsyncFunction("isScreenCaptureActive") {
      DeviceScreenCaptureService.active
    }

    AsyncFunction("captureScreenFrame") { timeoutMs: Double ->
      DeviceScreenCaptureService.captureLatestFrame(timeoutMs.toLong())
        ?: throw IllegalStateException("Screen capture is not active or no frame arrived before timeout. Request screen access first and retry.")
    }

    AsyncFunction("stopScreenCapture") {
      val context = appContext.reactContext ?: return@AsyncFunction false
      context.stopService(Intent(context, DeviceScreenCaptureService::class.java))
      true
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

  companion object {
    private const val SCREEN_CAPTURE_REQUEST = 41122
  }
}
