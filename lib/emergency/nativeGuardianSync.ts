import {
  supportsNativeOfflineGuardians,
  syncNativeGuardianContacts,
  clearNativeGuardianContacts,
} from "./nativeOfflineGuardians";

let paused = false;

let generation = 0;

let pendingSync: Promise<void> | null = null;

let pendingClear: Promise<void> | null = null;

export function resumeNativeGuardianSync() {
  paused = false;
}

export async function pauseNativeGuardianSync() {
  paused = true;
  generation++;
  pendingSync = null;
}

export async function syncNativeGuardians(): Promise<void> {
  if (
    paused ||
    pendingClear ||
    !supportsNativeOfflineGuardians()
  ) {
    return;
  }

  if (pendingSync) {
    return pendingSync;
  }

  const currentGeneration = generation;

  const operation = async () => {
    const result =
      await syncNativeGuardianContacts();

    if (
      paused ||
      currentGeneration !== generation
    ) {
      return;
    }

    if (
      !result ||
      result.success !== true ||
      !Number.isInteger(result.count) ||
      result.count < 0 ||
      result.count > 100
    ) {
      throw new Error(
        "Native guardian synchronisation failed."
      );
    }
  };

  const task = operation();

  pendingSync = task;

  try {
    await task;
  } finally {
    if (pendingSync === task) {
      pendingSync = null;
    }
  }
}

export async function clearNativeGuardianSession() {
  await pauseNativeGuardianSync();

  if (pendingClear) {
    return pendingClear;
  }

  const operation = async () => {
    if (supportsNativeOfflineGuardians()) {
      const result =
        await clearNativeGuardianContacts();

      if (!result || result.success !== true) {
        throw new Error(
          "Native guardian cleanup failed."
        );
      }
    }

    if (typeof window !== "undefined") {
      localStorage.removeItem(
        "myogun_offline_guardians"
      );

      localStorage.removeItem(
        "myogun_last_known_sos_location"
      );
    }
  };

  const task = operation();

  pendingClear = task;

  try {
    await task;
  } finally {
    if (pendingClear === task) {
      pendingClear = null;
    }
  }
}