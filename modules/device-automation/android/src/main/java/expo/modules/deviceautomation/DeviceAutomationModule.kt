package expo.modules.deviceautomation

import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Handler
import android.os.Looper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
  private val screenCaptureHandler = Handler(Looper.getMainLooper())
  private var screenCaptureTimeout: Runnable? = null

  private fun finishScreenCaptureRequest(success: Boolean) {
    screenCaptureTimeout?.let(screenCaptureHandler::removeCallbacks)
    screenCaptureTimeout = null
    val pending = screenCapturePromise
    screenCapturePromise = null
    pending?.resolve(success)
  }

  override fun definition() = ModuleDefinition {
    Name("DeviceAutomation")

    AsyncFunction("isAccessibilityServiceDeclared") {
      val context = appContext.reactContext ?: return@AsyncFunction false
      try {
        context.packageManager.getServiceInfo(
          ComponentName(context, DeviceActorAccessibilityService::class.java),
          0,
        )
        true
      } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        false
      }
    }

    AsyncFunction("isServiceEnabled") {
      val context = appContext.reactContext ?: return@AsyncFunction false
      val manager = context.getSystemService(AccessibilityManager::class.java)
      manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo.serviceInfo.name == DeviceActorAccessibilityService::class.java.name }
    }

    AsyncFunction("openAccessibilitySettings") {
      val context = appContext.currentActivity ?: appContext.reactContext ?: return@AsyncFunction false
      context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      true
    }

    AsyncFunction("requestScreenCapture") { promise: Promise ->
      val activity = appContext.currentActivity
      if (DeviceActorAccessibilityService.current() == null) {
        // Screen capture requires the accessibility tree so Android-marked
        // sensitive regions can be masked before pixels reach the model.
        promise.resolve(false)
        return@AsyncFunction
      }
      if (activity == null || DeviceScreenCaptureService.active || screenCapturePromise != null) {
        promise.resolve(DeviceScreenCaptureService.active)
        return@AsyncFunction
      }
      screenCapturePromise = promise
      val manager = activity.getSystemService(MediaProjectionManager::class.java)
      try {
        activity.startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_CAPTURE_REQUEST)
      } catch (_: Exception) {
        screenCapturePromise = null
        promise.resolve(false)
      }
    }.runOnQueue(Queues.MAIN)

    OnActivityResult { activity, payload ->
      if (payload.requestCode != SCREEN_CAPTURE_REQUEST) return@OnActivityResult
      val data = payload.data
      if (payload.resultCode == android.app.Activity.RESULT_OK && data != null) {
        val serviceIntent = Intent(activity, DeviceScreenCaptureService::class.java).apply {
          action = DeviceScreenCaptureService.ACTION_START
          putExtra(DeviceScreenCaptureService.EXTRA_RESULT_CODE, payload.resultCode)
          putExtra(DeviceScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        DeviceScreenCaptureService.onStartResult = { success ->
          finishScreenCaptureRequest(success)
        }
        screenCaptureTimeout = Runnable {
          DeviceScreenCaptureService.onStartResult = null
          finishScreenCaptureRequest(false)
        }.also { screenCaptureHandler.postDelayed(it, 15_000) }
        try {
          ContextCompat.startForegroundService(activity, serviceIntent)
        } catch (_: Exception) {
          DeviceScreenCaptureService.onStartResult = null
          finishScreenCaptureRequest(false)
        }
      } else {
        finishScreenCaptureRequest(false)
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
    }

    AsyncFunction("getRuntimeConditions") {
      val context = appContext.reactContext ?: return@AsyncFunction mapOf<String, Any?>()
      val battery = context.getSystemService(BatteryManager::class.java)
      val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      val propertyLevel = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
      val stickyLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val stickyScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
      val batteryPercent = if (propertyLevel in 0..100) propertyLevel
        else if (stickyLevel >= 0 && stickyScale > 0) ((stickyLevel * 100f) / stickyScale).toInt()
        else null
      val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
      val charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
      val powerManager = context.getSystemService(PowerManager::class.java)
      val connectivity = context.getSystemService(ConnectivityManager::class.java)
      val network = connectivity.activeNetwork
      val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
      val transport = when {
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "cellular"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "ethernet"
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true -> "bluetooth"
        network == null -> "offline"
        else -> "other"
      }
      mapOf(
        "batteryPercent" to batteryPercent,
        "charging" to charging,
        "powerSaveMode" to powerManager.isPowerSaveMode,
        "networkMetered" to connectivity.isActiveNetworkMetered,
        "networkTransport" to transport,
        "screenCaptureActive" to DeviceScreenCaptureService.active,
      )
    }

    AsyncFunction("listLaunchableApps") {
      val context = appContext.reactContext ?: return@AsyncFunction emptyList<Map<String, String>>()
      val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      context.packageManager.queryIntentActivities(launcherIntent, 0)
        .map { info ->
          mapOf(
            "packageName" to info.activityInfo.packageName,
            "name" to info.loadLabel(context.packageManager).toString(),
          )
        }
        .distinctBy { it["packageName"] }
        .sortedBy { it["name"]?.lowercase() }
        .take(100)
    }

    AsyncFunction("launchApp") { packageName: String ->
      val context = appContext.reactContext ?: return@AsyncFunction false
      if (packageName.isBlank() || packageName.length > 255) return@AsyncFunction false
      val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      val isLaunchable = context.packageManager.queryIntentActivities(launcherIntent, 0)
        .any { it.activityInfo.packageName == packageName }
      if (!isLaunchable) return@AsyncFunction false
      val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        ?: return@AsyncFunction false
      launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      context.startActivity(launchIntent)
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
