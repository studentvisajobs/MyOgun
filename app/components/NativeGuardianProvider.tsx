"use client";

import { useEffect } from "react";
import { usePathname } from "next/navigation";

import {
  syncNativeGuardians,
  resumeNativeGuardianSync,
  clearNativeGuardianSession,
} from "@/lib/emergency/nativeGuardianSync";

import {
  supportsNativeOfflineGuardians,
} from "@/lib/emergency/nativeOfflineGuardians";

export default function NativeGuardianProvider() {
  const pathname = usePathname();

  const isLogin = pathname === "/login";

  useEffect(() => {
    if (!supportsNativeOfflineGuardians()) {
      return;
    }

    let disposed = false;

    if (isLogin) {
      void clearNativeGuardianSession()
        .catch(() => {
          console.error(
            "Offline guardian cleanup failed."
          );
        });

      return;
    }

    resumeNativeGuardianSync();

    const synchronise = () => {
      if (
        disposed ||
        !navigator.onLine ||
        document.visibilityState !== "visible"
      ) {
        return;
      }

      void syncNativeGuardians().catch(() => {
        console.warn(
          "Offline guardian synchronisation unavailable."
        );
      });
    };

    synchronise();

    window.addEventListener(
      "online",
      synchronise
    );

    document.addEventListener(
      "visibilitychange",
      synchronise
    );

    const timer = window.setInterval(
      synchronise,
      60000
    );

    return () => {
      disposed = true;

      window.clearInterval(timer);

      window.removeEventListener(
        "online",
        synchronise
      );

      document.removeEventListener(
        "visibilitychange",
        synchronise
      );
    };
  }, [isLogin]);

  return null;
}