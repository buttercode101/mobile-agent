const { withAndroidManifest } = require("@expo/config-plugins");

/**
 * Google Play does not allow AccessibilityService to power an app that
 * autonomously initiates, plans and executes actions. Keep the full device
 * actor in direct-distribution builds, but remove the service declaration
 * from the Play-compatible build. This is a distribution boundary, not a
 * runtime toggle.
 */
module.exports = function withDeviceAutomationDistribution(config) {
  const distribution = process.env.MOBILE_AGENT_DISTRIBUTION || "direct";
  if (distribution !== "play") return config;

  return withAndroidManifest(config, (modConfig) => {
    const manifest = modConfig.modResults.manifest;
    manifest.$ = manifest.$ || {};
    manifest.$["xmlns:tools"] = "http://schemas.android.com/tools";

    const application = manifest.application?.[0];
    if (!application) return modConfig;

    application.service = application.service || [];
    application.service.push({
      $: {
        "android:name": "expo.modules.deviceautomation.DeviceActorAccessibilityService",
        "tools:node": "remove",
      },
    });

    return modConfig;
  });
};
