import { Capacitor } from "@capacitor/core";
import { PushNotifications } from "@capacitor/push-notifications";

export const EMERGENCY_CHANNEL_ID = "myogun_emergency_v2";

export function isNativeAndroid(): boolean {
  return (
    Capacitor.isNativePlatform() &&
    Capacitor.getPlatform() === "android"
  );
}

export async function createEmergencyChannel() {
  if (!isNativeAndroid()) return;

  await PushNotifications.createChannel({
    id: EMERGENCY_CHANNEL_ID,
    name: "MyOgun Emergency Alerts",
    description:
      "Critical SOS and personal safety alerts from protected contacts.",
    importance: 5,
    visibility: -1,
    vibration: true,
    sound: "myogun_emergency",
    lights: true,
    lightColor: "#FF0000",
  });
}

export async function requestNativePushPermission() {
  if (!isNativeAndroid()) return false;

  let permission = await PushNotifications.checkPermissions();

  if (permission.receive === "prompt") {
    permission = await PushNotifications.requestPermissions();
  }

  return permission.receive === "granted";
}