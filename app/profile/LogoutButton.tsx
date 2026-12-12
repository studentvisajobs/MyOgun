"use client";

import {
  clearNativeGuardianSession,
  resumeNativeGuardianSync,
} from "@/lib/emergency/nativeGuardianSync";


import { useState } from "react";
import {
  pausePushRegistration,
  resumePushRegistration,
} from "@/lib/notifications/pushLifecycle";
import { useRouter } from "next/navigation";

export default function LogoutButton() {
  const router = useRouter();
  const [loggingOut, setLoggingOut] =
    useState(false);

  async function logout() {
    try {
      setLoggingOut(true);

      await pausePushRegistration();
      await clearNativeGuardianSession();

      const pushToken = localStorage.getItem(
        "myogun_device_push_token"
      );

      if (pushToken) {
        const unregisterResponse = await fetch(
          "/api/notifications/unregister",
          {
            method: "POST",
            credentials: "include",
            headers: {
              "Content-Type": "application/json",
            },
            body: JSON.stringify({
              token: pushToken,
            }),
          }
        );

        if (!unregisterResponse.ok) {
          throw new Error(
            "Unable to unregister this device."
          );
        }

        localStorage.removeItem(
          "myogun_device_push_token"
        );
      }

      const response = await fetch("/api/logout", {
        method: "POST",
        credentials: "include",
        cache: "no-store",
      });

      if (!response.ok) {
        throw new Error("Logout failed.");
      }

      router.replace("/login");
      router.refresh();
    } catch (error) {
      resumePushRegistration();
      resumeNativeGuardianSync();
      console.error("Logout error:", error);
      alert(
        "Unable to log out. Please try again."
      );
    } finally {
      setLoggingOut(false);
    }
  }

  return (
    <button
      type="button"
      onClick={() => void logout()}
      disabled={loggingOut}
      className="mt-8 w-full rounded-full bg-red-600 py-4 font-black text-white disabled:cursor-not-allowed disabled:opacity-50"
    >
      {loggingOut ? "Logging out..." : "Logout"}
    </button>
  );
}