import {
  Capacitor,
  registerPlugin,
} from "@capacitor/core";

export type NativeGuardianContact = {
  id: string;
  name: string;
  phone: string;
};

export type NativeGuardianStatus = {
  configured: boolean;
  count?: number;
  savedAt?: number;
};

interface OfflineGuardianPlugin {
  saveContacts(): Promise<{
    success: boolean;
    count: number;
  }>;

  getStatus(options: {
    userId: string;
  }): Promise<NativeGuardianStatus>;

  clearContacts(): Promise<{
    success: boolean;
  }>;
}

const OfflineGuardian =
  registerPlugin<OfflineGuardianPlugin>(
    "OfflineGuardian"
  );

export function supportsNativeOfflineGuardians(): boolean {
  return (
    Capacitor.isNativePlatform() &&
    (["android", "ios"].includes(Capacitor.getPlatform())) &&
    Capacitor.isPluginAvailable("OfflineGuardian")
  );
}

export async function syncNativeGuardianContacts() {
  if (!supportsNativeOfflineGuardians()) {
    return null;
  }

  return OfflineGuardian.saveContacts();
}

export async function getNativeGuardianStatus(
  userId: string
): Promise<NativeGuardianStatus | null> {
  if (!supportsNativeOfflineGuardians()) {
    return null;
  }

  return OfflineGuardian.getStatus({
    userId,
  });
}

export async function clearNativeGuardianContacts() {
  if (!supportsNativeOfflineGuardians()) {
    return null;
  }

  return OfflineGuardian.clearContacts();
}