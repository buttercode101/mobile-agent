import { useFocusEffect, useRouter } from "expo-router";
import { ChevronLeft, Shield, Smartphone } from "lucide-react-native";
import { useCallback, useState } from "react";
import { Alert, Platform, Text, View } from "react-native";

import { Container } from "@/components/shared/container";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Separator } from "@/components/ui/separator";
import { useTheme } from "@/hooks/use-theme";
import {
  getDeviceRuntimeConditions,
  isAccessibilityAutomationIncluded,
  isDeviceActorEnabled,
  isDeviceScreenCaptureActive,
  openDeviceActorSettings,
  requestDeviceScreenCapture,
  stopDeviceScreenCapture,
} from "device-automation";

export default function DeviceControlSettingsScreen() {
  const router = useRouter();
  const theme = useTheme();
  const [accessibilityEnabled, setAccessibilityEnabled] = useState(false);
  const [accessibilityIncluded, setAccessibilityIncluded] = useState(false);
  const [screenCaptureActive, setScreenCaptureActive] = useState(false);
  const [runtimeConditions, setRuntimeConditions] = useState<Awaited<ReturnType<typeof getDeviceRuntimeConditions>> | null>(null);
  const [busy, setBusy] = useState<"accessibility" | "capture" | null>(null);

  const refresh = useCallback(async () => {
    if (Platform.OS !== "android") return;
    const [included, accessibility, capture, conditions] = await Promise.allSettled([
      isAccessibilityAutomationIncluded(),
      isDeviceActorEnabled(),
      isDeviceScreenCaptureActive(),
      getDeviceRuntimeConditions(),
    ]);
    setAccessibilityIncluded(included.status === "fulfilled" && included.value);
    setAccessibilityEnabled(accessibility.status === "fulfilled" && accessibility.value);
    setScreenCaptureActive(capture.status === "fulfilled" && capture.value);
    setRuntimeConditions(conditions.status === "fulfilled" ? conditions.value : null);
  }, []);

  useFocusEffect(
    useCallback(() => {
      let active = true;
      const check = async () => {
        if (!active) return;
        await refresh();
      };
      void check();
      const interval = setInterval(() => void check(), 1500);
      return () => {
        active = false;
        clearInterval(interval);
      };
    }, [refresh]),
  );

  const run = async (key: "accessibility" | "capture", action: () => Promise<unknown>) => {
    setBusy(key);
    try {
      await action();
      await refresh();
    } finally {
      setBusy(null);
    }
  };

  const confirmAccessibility = () => {
    Alert.alert(
      "Enable device control?",
      "Mobile Agent's AccessibilityService can read visible screen text and UI labels, tap, type, scroll and navigate across apps when you ask it to. It may encounter private content. Password and Android-marked sensitive fields are removed from the accessibility tree and masked in screenshots. Other visible content may still be shared, secure screens may be unavailable, and every device action requires a separate approval. This permission is optional and can be revoked in Android Settings at any time.",
      [
        { text: "Cancel", style: "cancel" },
        {
          text: "Continue to Android settings",
          onPress: () => void run("accessibility", openDeviceActorSettings),
        },
      ],
    );
  };

  return (
    <Container scroll contentClassName="gap-sp-4 py-sp-4" includeBottomTabInset={false}>
      <View className="flex-row items-center gap-sp-2">
        <Button
          leftIcon={<ChevronLeft color={theme.text} size={16} />}
          onPress={() => router.back()}
          size="icon-xs"
          variant="ghost"
        />
        <Text className="font-sans text-xl font-semibold text-foreground dark:text-foreground-dark">
          Device control
        </Text>
      </View>

      <Text className="font-sans text-sm leading-6 text-muted-foreground dark:text-muted-foreground-dark">
        {Platform.OS !== "android"
          ? "Device-control capabilities are available in Android builds."
          : accessibilityIncluded
            ? "Let the agent inspect and interact with Android apps only after you explicitly enable the system permission. You can revoke access at any time in Android Settings."
            : "This build supports app launching and power/network awareness. Screen capture and cross-app UI automation are unavailable in this distribution."}
      </Text>

      {Platform.OS !== "android" ? (
        <Card className="gap-sp-2 p-sp-4">
          <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
            Android only
          </Text>
          <Text className="font-sans text-sm text-muted-foreground dark:text-muted-foreground-dark">
            Accessibility automation and MediaProjection screen capture are available on Android builds.
          </Text>
        </Card>
      ) : (
        <>
          {!accessibilityIncluded ? (
            <Card className="gap-sp-2 p-sp-4">
              <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
                Accessibility automation not included
              </Text>
              <Text className="font-sans text-sm leading-5 text-muted-foreground dark:text-muted-foreground-dark">
                This distribution omits AccessibilityService automation. To avoid sending unredacted pixels to the model, screenshots are disabled too. The direct APK build includes the full device actor and sensitive-region screenshot masking.
              </Text>
            </Card>
          ) : (
          <Card className="overflow-hidden">
            <View className="flex-row items-start gap-sp-3 p-sp-4">
              <View className="h-10 w-10 items-center justify-center rounded-ui bg-secondary dark:bg-secondary-dark">
                <Smartphone color={theme.text} size={20} />
              </View>
              <View className="min-w-0 flex-1 gap-1">
                <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
                  Accessibility service
                </Text>
                <Text className="font-sans text-sm leading-5 text-muted-foreground dark:text-muted-foreground-dark">
                  Reads the visible UI hierarchy and performs user-requested taps, typing, scrolling and navigation. Password and Android-marked sensitive fields are redacted from the tree and masked in screenshots.
                </Text>
                <View className="mt-2 flex-row items-center gap-2">
                  <View className={accessibilityEnabled ? "h-2 w-2 rounded-full bg-green-600" : "h-2 w-2 rounded-full bg-muted-foreground"} />
                  <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                    {accessibilityEnabled ? "Enabled in Android" : "Not enabled"}
                  </Text>
                </View>
              </View>
            </View>
            <Separator />
            <View className="p-sp-4">
              <Button
                className="w-full"
                disabled={busy !== null}
                loading={busy === "accessibility"}
                onPress={confirmAccessibility}
                variant={accessibilityEnabled ? "outline" : "default"}
              >
                {accessibilityEnabled ? "Review Android permission" : "Open Accessibility settings"}
              </Button>
            </View>
          </Card>
          )}

          {accessibilityIncluded ? (
            <Card className="overflow-hidden">
              <View className="flex-row items-start gap-sp-3 p-sp-4">
                <View className="h-10 w-10 items-center justify-center rounded-ui bg-secondary dark:bg-secondary-dark">
                  <Shield color={theme.text} size={20} />
                </View>
                <View className="min-w-0 flex-1 gap-1">
                  <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
                    Screen sharing
                  </Text>
                  <Text className="font-sans text-sm leading-5 text-muted-foreground dark:text-muted-foreground-dark">
                    Requests one screenshot at a time. Android-marked sensitive fields are masked before the image reaches the model. Android shows its own consent prompt and a persistent notification while sharing is active.
                  </Text>
                  <View className="mt-2 flex-row items-center gap-2">
                    <View className={screenCaptureActive ? "h-2 w-2 rounded-full bg-green-600" : "h-2 w-2 rounded-full bg-muted-foreground"} />
                    <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                      {screenCaptureActive ? "Screen sharing active" : accessibilityEnabled ? "Not sharing" : "Enable Accessibility first"}
                    </Text>
                  </View>
                </View>
              </View>
              <Separator />
              <View className="gap-sp-3 p-sp-4">
                <Button
                  className="w-full"
                  disabled={busy !== null || (!accessibilityEnabled && !screenCaptureActive)}
                  loading={busy === "capture"}
                  onPress={() => run("capture", screenCaptureActive ? stopDeviceScreenCapture : requestDeviceScreenCapture)}
                  variant={screenCaptureActive ? "destructive" : "default"}
                >
                  {screenCaptureActive ? "Stop screen sharing" : accessibilityEnabled ? "Request screen-sharing consent" : "Enable Accessibility first"}
                </Button>
                <Text className="font-sans text-xs leading-5 text-muted-foreground dark:text-muted-foreground-dark">
                  Android-marked sensitive regions are masked, but other visible screen content may still be shared. Secure windows may appear blank. Stop sharing when the task is complete.
                </Text>
              </View>
            </Card>
          ) : (
            <Card className="gap-sp-2 p-sp-4">
              <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
                Screen capture unavailable
              </Text>
              <Text className="font-sans text-sm leading-5 text-muted-foreground dark:text-muted-foreground-dark">
                This distribution does not include the Accessibility service needed to identify and mask sensitive regions. Screenshots are disabled rather than sending unredacted screen pixels to the model.
              </Text>
            </Card>
          )}

          <Card className="gap-sp-3 p-sp-4">
            <Text className="font-sans text-base font-semibold text-foreground dark:text-foreground-dark">
              Battery and data
            </Text>
            <View className="flex-row flex-wrap gap-sp-2">
              <View className="rounded-ui bg-secondary px-sp-3 py-sp-2 dark:bg-secondary-dark">
                <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                  {runtimeConditions?.batteryPercent == null ? "Battery unavailable" : `Battery ${runtimeConditions.batteryPercent}%`}
                </Text>
              </View>
              <View className="rounded-ui bg-secondary px-sp-3 py-sp-2 dark:bg-secondary-dark">
                <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                  {runtimeConditions ? (runtimeConditions.charging ? "Charging" : "Not charging") : "Checking power"}
                </Text>
              </View>
              <View className="rounded-ui bg-secondary px-sp-3 py-sp-2 dark:bg-secondary-dark">
                <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                  {runtimeConditions ? (runtimeConditions.powerSaveMode ? "Power saver on" : "Power saver off") : "Checking power saver"}
                </Text>
              </View>
              <View className="rounded-ui bg-secondary px-sp-3 py-sp-2 dark:bg-secondary-dark">
                <Text className="font-sans text-xs font-medium text-foreground dark:text-foreground-dark">
                  {runtimeConditions ? (runtimeConditions.networkMetered ? "Metered connection" : `Network: ${runtimeConditions.networkTransport}`) : "Checking network"}
                </Text>
              </View>
            </View>
            <Text className="font-sans text-xs leading-5 text-muted-foreground dark:text-muted-foreground-dark">
              The agent can use these device conditions to make more conservative choices about long-running work and mobile-data use.
            </Text>
          </Card>
        </>
      )}
    </Container>
  );
}
