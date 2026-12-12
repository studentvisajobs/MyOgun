"use client";

import { useEffect } from "react";
import {
  resumePushRegistration,
  runPushRegistration,
  isPushRegistrationPaused,
} from "@/lib/notifications/pushLifecycle";
import { usePathname, useRouter } from "next/navigation";
import { PushNotifications } from "@capacitor/push-notifications";
import { LocalNotifications } from "@capacitor/local-notifications";
import type { PluginListenerHandle } from "@capacitor/core";

import {
  isNativeAndroid,
  createEmergencyChannel,
  requestNativePushPermission,
} from "@/lib/notifications/nativePush";

export default function PushNotificationProvider() {
  const pathname = usePathname();
  const router = useRouter();

  useEffect(() => {
    if (pathname === "/login") return;

    resumePushRegistration();

    let disposed = false;
    const listeners: PluginListenerHandle[] = [];

    async function saveToken(
      token: string,
      platform: "ANDROID" | "WEB"
    ) {
      if (disposed || !token || isPushRegistrationPaused()) return;

      await runPushRegistration(async () => {
        if (disposed || isPushRegistrationPaused()) return;

      const response = await fetch(
        "/api/notifications/register",
        {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
          },
          body: JSON.stringify({ token, platform }),
        }
      );

      if (!response.ok) {
        throw new Error("Unable to register push token.");
      }

      localStorage.setItem(
        "myogun_device_push_token",
        token
      );

      console.log("MyOgun push registration successful.");
      });
    }

    async function trackListener(
      listener: PluginListenerHandle
    ) {
      if (disposed) {
        await listener.remove();
      } else {
        listeners.push(listener);
      }
    }

    async function registerPush() {
      try {
        const auth = await fetch(
          "/api/notifications/register",
          {
            credentials: "include",
            cache: "no-store",
          }
        );

        if (!auth.ok || disposed) return;

        if (isNativeAndroid()) {
          const granted =
            await requestNativePushPermission();

          if (!granted || disposed) return;

          await createEmergencyChannel();

          if (disposed) return;

          await trackListener(
            await PushNotifications.addListener(
              "registration",
              (token) => {
                void saveToken(
                  token.value,
                  "ANDROID"
                ).catch(console.error);
              }
            )
          );

          await trackListener(
            await PushNotifications.addListener(
              "registrationError",
              (error) => {
                console.error(
                  "Native push registration failed:",
                  error
                );
              }
            )
          );

          await trackListener(
            await PushNotifications.addListener(
              "pushNotificationActionPerformed",
              (action) => {
                if (
                  disposed ||
                  isPushRegistrationPaused()
                ) return;

                const destination =
                  action.notification.data?.clickAction;

                if (
                  typeof destination === "string" &&
                  (
                    destination === "/guardian" ||
                    /^\/guardian\/respond\/[A-Za-z0-9_%.-]+$/.test(
                      destination
                    )
                  )
                ) {
                  router.push(destination);
                } else {
                  router.push("/guardian");
                }
              }
            )
          );

          await trackListener(
            await PushNotifications.addListener(
              "pushNotificationReceived",
              (notification) => {
                if (
                  disposed ||
                  isPushRegistrationPaused() ||
                  notification.data?.emergency !== "true"
                ) return;

                void LocalNotifications.schedule({
                  notifications: [
                    {
                      id: Math.floor(
                        Math.random() * 2147483646
                      ) + 1,
                      title: "MyOgun Emergency Alert",
                      body: "A protected contact needs your attention. Open MyOgun to respond.",
                      channelId: "myogun_emergency_v2",
                      extra: {
                        clickAction:
                          notification.data?.clickAction,
                      },
                    },
                  ],
                }).catch((error) => {
                  console.error(
                    "Foreground emergency alert failed:",
                    error
                  );
                });
              }
            )
          );

          await trackListener(
            await LocalNotifications.addListener(
              "localNotificationActionPerformed",
              (action) => {
                if (
                  disposed ||
                  isPushRegistrationPaused()
                ) return;

                const destination =
                  action.notification.extra?.clickAction;

                if (
                  typeof destination === "string" &&
                  (
                    destination === "/guardian" ||
                    /^\/guardian\/respond\/[A-Za-z0-9_%.-]+$/.test(
                      destination
                    )
                  )
                ) {
                  router.push(destination);
                } else {
                  router.push("/guardian");
                }
              }
            )
          );

          if (!disposed) {
            await PushNotifications.register();
          }

          return;
        }

        if (
          !("serviceWorker" in navigator) ||
          !("Notification" in window)
        ) return;

        const { messaging } =
          await import("@/lib/firebase/client");

        const { getToken } =
          await import("@firebase/messaging");

        if (!messaging || disposed) return;

        const permission =
          await Notification.requestPermission();

        if (permission !== "granted" || disposed) return;

        const registration =
          await navigator.serviceWorker.register(
            "/firebase-messaging-sw.js"
          );

        const token = await getToken(messaging, {
          vapidKey:
            process.env.NEXT_PUBLIC_FIREBASE_VAPID_KEY,
          serviceWorkerRegistration: registration,
        });

        if (token && !disposed) {
          await saveToken(token, "WEB");
        }
      } catch (error) {
        console.error(
          "MyOgun push registration failed:",
          error
        );
      }
    }

    void registerPush();

    return () => {
      disposed = true;

      for (const listener of listeners) {
        void listener.remove();
      }
    };
  }, [pathname === "/login"]);

  return null;
}