import { requireNativeModule } from 'expo'
import { Platform } from 'react-native'

export type DeviceNode = {
  id: string
  text?: string | null
  description?: string | null
  viewId?: string | null
  className?: string | null
  clickable: boolean
  editable: boolean
  scrollable: boolean
  enabled: boolean
  focused: boolean
  sensitive?: boolean
  visibleToUser?: boolean
  bounds: { left: number; top: number; right: number; bottom: number }
}

export type DeviceScreenTree = {
  available: boolean
  treeVersion?: number
  stale?: boolean
  packageName?: string | null
  className?: string | null
  windowId?: number
  nodes: DeviceNode[]
}

type NativeDeviceAutomation = {
  isAccessibilityServiceDeclared(): Promise<boolean>
  isServiceEnabled(): Promise<boolean>
  openAccessibilitySettings(): Promise<boolean>
  getRuntimeConditions(): Promise<{ batteryPercent: number | null; charging: boolean; powerSaveMode: boolean; networkMetered: boolean; networkTransport: string; screenCaptureActive: boolean }>
  listLaunchableApps(): Promise<Array<{ name: string; packageName: string }>>
  launchApp(packageName: string): Promise<boolean>
  requestScreenCapture(): Promise<boolean>
  isScreenCaptureActive(): Promise<boolean>
  captureScreenFrame(timeoutMs: number): Promise<{ base64: string; width: number; height: number; mimeType: string; redactedRegions: number }>
  stopScreenCapture(): Promise<boolean>
  getScreenTree(): Promise<DeviceScreenTree>
  performNodeAction(path: string, treeVersion: number, action: 'click' | 'focus' | 'setText' | 'scrollForward' | 'scrollBackward' | 'longClick', value?: string | null): Promise<boolean>
  performGesture(x: number, y: number, endX: number, endY: number, durationMs: number, treeVersion: number): Promise<boolean>
  performGlobalAction(action: 'back' | 'home' | 'recents' | 'notifications' | 'quickSettings'): Promise<boolean>
}

const Native = Platform.OS === 'android'
  ? requireNativeModule<NativeDeviceAutomation>('DeviceAutomation')
  : null

export const isDeviceAutomationAvailable = Platform.OS === 'android'

export async function isAccessibilityAutomationIncluded(): Promise<boolean> {
  return Native ? Native.isAccessibilityServiceDeclared() : false
}

export async function isDeviceActorEnabled(): Promise<boolean> {
  return Native ? Native.isServiceEnabled() : false
}

export async function openDeviceActorSettings(): Promise<boolean> {
  return Native ? Native.openAccessibilitySettings() : false
}

export async function getDeviceRuntimeConditions() {
  return Native
    ? Native.getRuntimeConditions()
    : { batteryPercent: null, charging: false, powerSaveMode: false, networkMetered: false, networkTransport: 'unknown', screenCaptureActive: false }
}

export async function getLaunchableDeviceApps() {
  return Native ? Native.listLaunchableApps() : []
}

export async function launchDeviceApp(packageName: string): Promise<boolean> {
  return Native ? Native.launchApp(packageName) : false
}

export async function requestDeviceScreenCapture(): Promise<boolean> {
  return Native ? Native.requestScreenCapture() : false
}

export async function isDeviceScreenCaptureActive(): Promise<boolean> {
  return Native ? Native.isScreenCaptureActive() : false
}

export async function captureDeviceScreenFrame(timeoutMs = 4000) {
  return Native ? Native.captureScreenFrame(timeoutMs) : null
}

export async function stopDeviceScreenCapture(): Promise<boolean> {
  return Native ? Native.stopScreenCapture() : false
}

export async function getDeviceScreenTree(): Promise<DeviceScreenTree> {
  return Native
    ? Native.getScreenTree()
    : { available: false, nodes: [] }
}

export async function performDeviceNodeAction(
  path: string,
  treeVersion: number,
  action: 'click' | 'focus' | 'setText' | 'scrollForward' | 'scrollBackward' | 'longClick',
  value?: string | null,
): Promise<boolean> {
  return Native ? Native.performNodeAction(path, treeVersion, action, value ?? null) : false
}

export async function performDeviceGesture(
  x: number, y: number, endX: number, endY: number, durationMs: number, treeVersion: number,
): Promise<boolean> {
  return Native ? Native.performGesture(x, y, endX, endY, durationMs, treeVersion) : false
}

export async function performDeviceGlobalAction(
  action: 'back' | 'home' | 'recents' | 'notifications' | 'quickSettings',
): Promise<boolean> {
  return Native ? Native.performGlobalAction(action) : false
}
