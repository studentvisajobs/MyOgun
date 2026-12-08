"use client";

import { useEffect, useRef, useState } from "react";
import ResponderStatus from "./components/ResponderStatus";

import { EmergencyEngine } from "@/lib/emergency/EmergencyEngine";
import type {
  EmergencyLocation,
  EmergencyStatus,
  EmergencyTimelineItem,
} from "@/lib/emergency/EmergencyTypes";
import { EvidenceEngine } from "@/lib/evidence/EvidenceEngine";

const OFFLINE_GUARDIANS_KEY =
  "myogun_offline_guardians";

type OfflineGuardianContact = {
  id: string;
  name: string;
  phone: string;
};

export default function SilentSOSClient({
  compact = false,
}: {
  compact?: boolean;
}) {
  const [active, setActive] = useState(false);
  const [seconds, setSeconds] = useState(0);

  const [startedAt, setStartedAt] =
    useState<string | null>(null);

  const [status, setStatus] =
    useState<EmergencyStatus>("READY");

  const [battery, setBattery] =
    useState<number | null>(null);

  const [location, setLocation] =
    useState<EmergencyLocation | null>(null);

  const [sessionId, setSessionId] =
  useState<string | null>(null);

  const [guardianSessionId, setGuardianSessionId] =
    useState<string | null>(null);

  const [timeline, setTimeline] =
    useState<EmergencyTimelineItem[]>([]);

  const [holdProgress, setHoldProgress] =
    useState(0);

  const [isOnline, setIsOnline] =
    useState(true);

  const [offlineGuardians, setOfflineGuardians] =
    useState<OfflineGuardianContact[]>([]);

  const [responders, setResponders] = useState<
    {
      id: string;
      guardianName: string;
      guardianPhone: string;
      status: string;
    }[]
  >([]);

  const engineRef =
    useRef<EmergencyEngine | null>(null);

  const evidenceRef =
    useRef<EvidenceEngine | null>(null);

  const holdTimerRef =
    useRef<NodeJS.Timeout | null>(null);

  const activatedRef =
    useRef(false);
  const [resuming, setResuming] = useState(true);

  useEffect(() => {
    setTimeline([
      {
        time: new Date().toLocaleTimeString(),
        message: "Silent SOS ready.",
      },
    ]);

    evidenceRef.current =
      new EvidenceEngine();

    engineRef.current =
      new EmergencyEngine({
        mode: "SILENT_SOS",

        onTimeline: (item) =>
          setTimeline((old) => [
            item,
            ...old,
          ]),

        onLocation: (loc) => {
          setLocation(loc);

          if (
            Number.isFinite(loc.latitude) &&
            Number.isFinite(loc.longitude) &&
            loc.latitude >= -90 &&
            loc.latitude <= 90 &&
            loc.longitude >= -180 &&
            loc.longitude <= 180 &&
    typeof loc.timestamp === "number" &&
    Number.isFinite(loc.timestamp) &&
    loc.timestamp > 0 &&
    loc.timestamp <= Date.now()
          ) {
            try {
              const key = "myogun_last_known_sos_location";
              const previous = localStorage.getItem(key);
              let previousTime = 0;

              if (previous) {
                try {
                  const parsed = JSON.parse(previous);
                  const parsedTime = Date.parse(parsed?.savedAt);
                  if (Number.isFinite(parsedTime)) {
                    previousTime = parsedTime;
                  }
                } catch {
                  // Invalid previous cache; allow replacement.
                }
              }

              if (loc.timestamp <= previousTime) {
                return;
              }

              localStorage.setItem(
                key,
                JSON.stringify({
                  latitude: loc.latitude,
                  longitude: loc.longitude,
                  savedAt: new Date(loc.timestamp).toISOString(),
                })
              );
            } catch {
              // Storage unavailable; live SOS continues.
            }
          }
        },

        onBattery: (level) =>
          setBattery(level),

        onStartedAt: (value) => {
          setStartedAt(value);
        },

      onSession: async (id, guardianId) => {
        setSessionId(id);
        setGuardianSessionId(guardianId ?? null);

          if (guardianId) {
            try {
              await evidenceRef.current?.createEvidence(
                {
                  sessionId: guardianId,
                  mode: "SOS",
                  type: "LOCATION",

                  latitude:
                    location?.latitude ??
                    null,

                  longitude:
                    location?.longitude ??
                    null,

                  accuracy:
                    location?.accuracy ??
                    null,

                  batteryLevel:
                    battery,

                  networkStatus:
                    navigator.onLine
                      ? "ONLINE"
                      : "OFFLINE",
                }
              );

              setTimeline((old) => [
                {
                  time: new Date().toLocaleTimeString(),
                  message:
                    "Initial SOS location evidence saved.",
                },
                ...old,
              ]);
            } catch {
              setTimeline((old) => [
                {
                  time: new Date().toLocaleTimeString(),
                  message:
                    "Evidence queued for later upload.",
                },
                ...old,
              ]);
            }
          }
        },

        onStatus: (newStatus) => {
          setStatus(newStatus);

          setActive(
            newStatus === "ACTIVE"
          );
        },
      });

    void engineRef.current.resume().finally(() => setResuming(false));

    return () => {
      engineRef.current?.dispose();
      engineRef.current = null;
    };
  }, []);

  useEffect(() => {
    if (!active || !startedAt) {
      return;
    }

    const updateTimer = () => {
      const startTime =
        new Date(startedAt).getTime();

      if (Number.isNaN(startTime)) {
        return;
      }

      const elapsed =
        Math.floor(
          (Date.now() - startTime) /
            1000
        );

      setSeconds(
        Math.max(0, elapsed)
      );
    };

    updateTimer();

    const timer =
      setInterval(
        updateTimer,
        1000
      );

    return () => {
      clearInterval(timer);
    };
  }, [active, startedAt]);

  useEffect(() => {
    const updateNetworkStatus = () => {
      setIsOnline(
        navigator.onLine
      );
    };

    updateNetworkStatus();

    window.addEventListener(
      "online",
      updateNetworkStatus
    );

    window.addEventListener(
      "offline",
      updateNetworkStatus
    );

    return () => {
      window.removeEventListener(
        "online",
        updateNetworkStatus
      );

      window.removeEventListener(
        "offline",
        updateNetworkStatus
      );
    };
  }, []);

  useEffect(() => {
    function loadCachedGuardians() {
      try {
        const stored =
          localStorage.getItem(
            OFFLINE_GUARDIANS_KEY
          );

        if (!stored) {
          return;
        }

        const parsed =
          JSON.parse(
            stored
          ) as OfflineGuardianContact[];

        if (Array.isArray(parsed)) {
          setOfflineGuardians(
            parsed
          );
        }
      } catch (error) {
        console.error(
          "Load cached guardians error:",
          error
        );
      }
    }

    async function refreshGuardianCache() {
      if (!navigator.onLine) {
        return;
      }

      try {
        const response =
          await fetch(
            "/api/guardian/offline-contacts",
            {
              cache: "no-store",
            }
          );

        if (!response.ok) {
          return;
        }

        const data =
          await response.json();

        const contacts =
          Array.isArray(
            data?.contacts
          )
            ? data.contacts
            : [];

        localStorage.setItem(
          OFFLINE_GUARDIANS_KEY,
          JSON.stringify(
            contacts
          )
        );

        setOfflineGuardians(
          contacts
        );
      } catch (error) {
        console.error(
          "Refresh guardian cache error:",
          error
        );
      }
    }

    loadCachedGuardians();

    void refreshGuardianCache();

    const handleOnline = () => {
      void refreshGuardianCache();
    };

    window.addEventListener(
      "online",
      handleOnline
    );

    return () => {
      window.removeEventListener(
        "online",
        handleOnline
      );
    };
  }, []);
  useEffect(() => {
    if (!guardianSessionId) {
      setResponders([]);
      return;
    }

    const fetchResponders =
      async () => {
        try {
          const res =
            await fetch(
              `/api/guardian/responders?sessionId=${guardianSessionId}`
            );

          if (!res.ok) {
            return;
          }

          const data =
            await res.json();

          setResponders(
            data.responders
          );
        } catch (err) {
          console.error(err);
        }
      };

    void fetchResponders();

    const interval =
      setInterval(
        fetchResponders,
        5000
      );

    return () =>
      clearInterval(interval);
    }, [guardianSessionId]);

    useEffect(() => {
      if (!guardianSessionId) {
        return;
      }

      const loadTimeline =
      async () => {
        try {
          const res =
            await fetch(
             `/api/guardian/timeline?sessionId=${guardianSessionId}`
            );

          if (!res.ok) {
            return;
          }

          const data =

            await res.json();

          setTimeline(
            data.timeline.map(
              (item: {
                createdAt: string;
                message: string;
              }) => ({
                time: new Date(
                  item.createdAt
                ).toLocaleTimeString(),

                message:
                  item.message,
              })
            )
          );
        } catch (error) {
          console.error(
            "Timeline restore error:",
            error
          );
        }
      };

    void loadTimeline();
 }, [guardianSessionId]);

  function formatTime(
    sec: number
  ) {
    const mins =
      Math.floor(sec / 60);

    const secs =
      sec % 60;

    return `${String(
      mins
    ).padStart(
      2,
      "0"
    )}:${String(
      secs
    ).padStart(
      2,
      "0"
    )}`;
  }

  useEffect(() => {
    return () => {
      if (holdTimerRef.current) {
        clearInterval(holdTimerRef.current);
        holdTimerRef.current = null;
      }
    };
  }, []);
  function clearHoldTimer() {
    if (holdTimerRef.current) {
      clearInterval(holdTimerRef.current);
      holdTimerRef.current = null;
    }
  }

  function startHold() {
    if (      active ||
      resuming ||
      status === "STARTING" ||
      activatedRef.current ||
      holdTimerRef.current
    ) {
      return;
    }

    activatedRef.current = false;
    setHoldProgress(0);

    let progress = 0;

    holdTimerRef.current = setInterval(() => {
      progress = Math.min(progress + 4, 100);
      setHoldProgress(progress);

      if (progress >= 100 && !activatedRef.current) {
        activatedRef.current = true;
        clearHoldTimer();

        setSeconds(0);
        setStartedAt(null);

        void engineRef.current?.start();
      }
    }, 100);
  }

  function cancelHold() {
    clearHoldTimer();

    if (!active && !activatedRef.current) {
      setHoldProgress(0);
    }
  }
  const liveGuardian =
    responders.find(
      (responder) =>
        Boolean(responder.guardianPhone)
    );

  const cachedGuardian =
    offlineGuardians.find(
      (guardian) =>
        Boolean(guardian.phone)
    );

  const emergencyGuardian = liveGuardian
    ? {
        name: liveGuardian.guardianName,
        phone: liveGuardian.guardianPhone,
      }
    : cachedGuardian
      ? {
          name: cachedGuardian.name,
          phone: cachedGuardian.phone,
        }
      : null;

  function sendOfflineEmergencySMS() {
    const guardianPhone = emergencyGuardian?.phone;

    if (!guardianPhone) {
      setTimeline((old) => [
        {
          time: new Date().toLocaleTimeString(),
          message:
            "No guardian phone number is available for emergency SMS.",
        },
        ...old,
      ]);
      return;
    }

    const phone = guardianPhone.replace(/[^\d+]/g, "");

    if (!phone) {
      setTimeline((old) => [
        {
          time: new Date().toLocaleTimeString(),
          message: "Guardian phone number is invalid.",
        },
        ...old,
      ]);
      return;
    }

    let savedLocation: {
      latitude: number;
      longitude: number;
      savedAt: string;
    } | null = null;

    try {
      const raw = localStorage.getItem(
        "myogun_last_known_sos_location"
      );
      if (raw) {
        const value = JSON.parse(raw);
        const time = Date.parse(value?.savedAt);
        if (
          typeof value?.latitude === "number" &&
          typeof value?.longitude === "number" &&
          Number.isFinite(value.latitude) &&
          Number.isFinite(value.longitude) &&
          Math.abs(value.latitude) <= 90 &&
          Math.abs(value.longitude) <= 180 &&
          Number.isFinite(time) &&
          time <= Date.now()
        ) {
          savedLocation = value;
        }
      }
    } catch {
      // Continue without a saved location.
    }
    const messageLines = [
      "MYOGUN EMERGENCY SOS",
      "",
      "I may be in danger and need immediate assistance.",
      "",
    ];

    const validLive =
      location !== null &&
      Number.isFinite(location.latitude) &&
      Number.isFinite(location.longitude) &&
      Math.abs(location.latitude) <= 90 &&
      Math.abs(location.longitude) <= 180;

    const coordinates = savedLocation ?? (validLive ? location : null);

    if (coordinates) {
      const lat = coordinates.latitude.toFixed(6);
      const lng = coordinates.longitude.toFixed(6);

      messageLines.push(
        `Last available location: ${lat}, ${lng}`,
        `https://maps.google.com/?q=${lat},${lng}`
      );

      if (savedLocation && coordinates === savedLocation) {
        messageLines.push(
          `Location recorded: ${savedLocation.savedAt}`,
          "WARNING: Last recorded location only. Current position is not confirmed."
        );
      } else {
        messageLines.push(
          "WARNING: Location timestamp unavailable. Current position is not confirmed."
        );
      }
      messageLines.push("");
    } else {
      messageLines.push(
        "My location is currently unavailable.",
        "Please contact me to establish my location.",
        ""
      );
    }

    messageLines.push(
      "Please contact me or seek emergency assistance immediately.",
      "Prepared using MyOgun emergency SMS."
    );

    const message = messageLines.join("\n");

    setTimeline((old) => [
      {
        time: new Date().toLocaleTimeString(),
        message:
          "Opening SMS app. Press Send to notify your guardian.",
      },
      ...old,
    ]);

    window.location.href =
      `sms:${phone}?body=${encodeURIComponent(message)}`;
  }
  async function stopSOS() {
    if (
      !engineRef.current
    ) {
      return;
    }

    try {
      await engineRef.current.stop();

      setSeconds(0);
      setStartedAt(null);
      setHoldProgress(0);
      setSessionId(null);
      setGuardianSessionId(null);
      setResponders([]);
    } catch (error) {
      console.error(
        "Stop SOS error:",
        error
      );

      setTimeline((old) => [
        {
          time: new Date().toLocaleTimeString(),
          message:
            "Unable to stop SOS. Please try again.",
        },
        ...old,
      ]);
    }
  }

  if (compact) {
    return (
      <section className="rounded-3xl border border-red-500/40 bg-red-950/30 p-5 text-center shadow-lg">
        <p className="text-sm font-bold uppercase tracking-widest text-red-300">
          Emergency SOS
        </p>

        <p className="mt-2 text-sm text-white/70">
          {resuming
              ? "Checking for an existing emergency..."
              : active && !isOnline
                ? "Offline SOS active. Guardian notification is not confirmed. Open the emergency dashboard to prepare an SMS."
                : active
                  ? "SOS active. Open the emergency dashboard to check alert delivery and responders."
                  : status === "STARTING"
                    ? "Activating emergency protection..."
                    : "Hold SOS for 2.5 seconds to request emergency help."}
        </p>

        <div className="mt-5 flex justify-center">
          <button
            type="button"
            disabled={active || resuming}
            onPointerDown={startHold}
            onPointerUp={cancelHold}
            onKeyDown={(event) => {
              if (
                (event.key === " " || event.key === "Enter") &&
                !event.repeat
              ) {
                event.preventDefault();
                startHold();
              }
            }}
            onKeyUp={(event) => {
              if (event.key === " " || event.key === "Enter") {
                event.preventDefault();
                cancelHold();
              }
            }}
            onPointerCancel={cancelHold}
            onPointerLeave={cancelHold}
            onContextMenu={(event) => event.preventDefault()}
            className={`flex h-24 w-24 touch-none select-none items-center justify-center rounded-full border-4 border-white/30 text-3xl font-black text-white shadow-xl ${
              active
                ? "bg-red-900"
                : "bg-red-600 active:scale-95"
            }`}
          >
            {active ? "ACTIVE" : "SOS"}
          </button>
        </div>

        {!active && (
          <div className="mx-auto mt-4 h-2 max-w-xs overflow-hidden rounded-full bg-white/10">
            <div
              className="h-full bg-red-500 transition-all"
              style={{ width: `${holdProgress}%` }}
            />
          </div>
        )}

        <a
          href="/silent-sos"
          className="mt-5 inline-block text-sm font-semibold text-red-300 underline"
        >
          {active ? "Open emergency dashboard" : "View Silent SOS details"}
        </a>
      </section>
    );
  }
  return (
    <>
      <section className="rounded-[2rem] border border-red-500/30 bg-red-500/10 p-6 text-center shadow-2xl">
        <div
          className={`mx-auto flex h-56 w-56 items-center justify-center rounded-full border ${
            active
              ? "animate-pulse border-red-500 bg-red-500/30"
              : "border-red-500 bg-red-500/10"
          }`}
        >
          <div>
            <p className="text-6xl">
              🚨
            </p>

            <p className="mt-4 text-2xl font-black">
              {active
                ? "LIVE"
                : "READY"}
            </p>

            <p className="mt-2 text-white/60">
              {active
                ? formatTime(
                    seconds
                  )
                : "Hold below"}
            </p>
          </div>
        </div>

        {!active ? (
          <div className="mt-8">
            <button
              type="button"
              onMouseDown={
                startHold
              }
              onMouseUp={
                cancelHold
              }
              onMouseLeave={
                cancelHold
              }
              onTouchStart={
                startHold
              }
              onTouchEnd={
                cancelHold
              }
              className="w-full rounded-full bg-red-600 py-4 text-lg font-black text-white"
            >
              Hold to Activate
              SOS
            </button>

            <div className="mt-4 h-3 overflow-hidden rounded-full bg-white/10">
              <div
                className="h-full rounded-full bg-red-500 transition-all"
                style={{
                  width: `${holdProgress}%`,
                }}
              />
            </div>

            <p className="mt-3 text-xs text-white/50">
              Release before
              completion to
              cancel.
            </p>
          </div>
        ) : (
          <button
            type="button"
            onClick={() => {
              void stopSOS();
            }}
            className="mt-8 w-full rounded-full bg-white py-4 text-lg font-black text-black"
          >
            Stop SOS
          </button>
        )}
      </section>

      <section className="mt-6 rounded-[2rem] border border-red-500/20 bg-[#111] p-5">
        <div className="flex items-start justify-between gap-4">
          <div>
            <p className="text-sm font-black tracking-[0.25em] text-red-300">
              EMERGENCY ENGINE
            </p>

            <h2 className="mt-2 text-3xl font-black">
              SOS Command
            </h2>
          </div>

          <span className="rounded-full bg-red-500/20 px-4 py-2 text-xs font-black text-red-300">
            {status}
          </span>
        </div>

        <div className="mt-5 rounded-3xl border border-white/10 bg-black/30 p-4">
          <div className="flex items-center justify-between">
            <span className="text-white/60">
              Mode
            </span>

            <strong>
              SOS
            </strong>
          </div>

          <div className="mt-3 flex items-center justify-between">
            <span className="text-white/60">
              Session
            </span>

            <strong>
              {sessionId
                ? "Saved ✅"
                : active
                  ? "Offline"
                  : "Not Started"}
            </strong>
          </div>
        </div>

        <div className="mt-4 grid grid-cols-2 gap-3">
          <div className="rounded-3xl border border-white/10 bg-black/30 p-4">
            <p className="text-2xl">
              📍
            </p>

            <p className="mt-3 text-sm text-white/50">
              GPS
            </p>

            <p className="mt-1 font-black">
              {location
                ? "Connected"
                : "Waiting"}
            </p>
          </div>

          <div className="rounded-3xl border border-white/10 bg-black/30 p-4">
            <p className="text-2xl">
              🔋
            </p>

            <p className="mt-3 text-sm text-white/50">
              Battery
            </p>

            <p className="mt-1 font-black">
              {battery !== null
                ? `${battery}%`
                : "--"}
            </p>
          </div>
        </div>

        {location && (
          <div className="mt-4 rounded-3xl border border-white/10 bg-black/30 p-4 text-sm text-white/60">
            <p>
              Latitude:{" "}
              {location.latitude.toFixed(
                6
              )}
            </p>

            <p className="mt-1">
              Longitude:{" "}
              {location.longitude.toFixed(
                6
              )}
            </p>

            <p className="mt-1">
              Accuracy:{" "}
              {location.accuracy
                ? `${Math.round(
                    location.accuracy
                  )}m`
                : "--"}
            </p>
          </div>
        )}
      </section>

      {active &&
        !isOnline && (
          <section className="mt-6 rounded-[2rem] border border-orange-500/40 bg-orange-500/10 p-5">
            <div className="flex items-start gap-3">
              <span className="text-3xl">
                📵
              </span>

              <div>
                <p className="text-xs font-black tracking-[0.2em] text-orange-300">
                  OFFLINE
                  EMERGENCY MODE
                </p>

                <h2 className="mt-2 text-2xl font-black text-white">
                  Internet
                  connection
                  unavailable
                </h2>

                <p className="mt-2 text-sm leading-6 text-white/70">
                  MyOgun is
                  continuing to
                  track your
                  location on this
                  device. Your
                  emergency will
                  synchronise
                  automatically
                  when internet
                  returns.
                </p>
              </div>
            </div>

            {location && (
              <div className="mt-4 rounded-2xl bg-black/30 p-4">
                <p className="text-xs text-white/50">
                  LAST KNOWN
                  LOCATION
                </p>

                <p className="mt-1 font-bold text-white">
                  {location.latitude.toFixed(
                    6
                  )}
                  ,{" "}
                  {location.longitude.toFixed(
                    6
                  )}
                </p>

                {location.accuracy && (
                  <p className="mt-1 text-xs text-white/50">
                    Accuracy
                    approximately{" "}
                    {Math.round(
                      location.accuracy
                    )}
                    m
                  </p>
                )}
              </div>
            )}

            {emergencyGuardian && (
              <div className="mt-4 rounded-2xl border border-white/10 bg-black/30 p-4">
                <p className="text-xs text-white/50">
                  EMERGENCY GUARDIAN
                </p>

                <p className="mt-1 font-bold text-white">
                  {emergencyGuardian.name}
                </p>

                <p className="mt-1 text-sm text-white/60">
                  {emergencyGuardian.phone}
                </p>

                <a
                  href={`tel:${emergencyGuardian.phone}`}
                  className="mt-4 block w-full rounded-full bg-white px-5 py-3 text-center font-black text-black"
                >
                  📞 Call Guardian
                </a>
              </div>
            )}

            <button
              type="button"
              onClick={
                sendOfflineEmergencySMS
              }
              disabled={!emergencyGuardian}
              className="mt-4 w-full rounded-full bg-orange-500 px-5 py-4 font-black text-black disabled:opacity-40"
            >
              📱 Send
              Emergency SMS
            </button>

            <p className="mt-3 text-center text-xs text-white/50">
              {emergencyGuardian
                ? `SMS will be prepared for ${emergencyGuardian.name}.`
                : "No cached Guardian is available for offline contact."}
            </p>
          </section>
        )}

      <ResponderStatus
        responders={
          responders
        }
      />

      <section className="mt-6 rounded-[2rem] border border-white/10 bg-[#111] p-5">
        <h2 className="text-xl font-black">
          SOS Timeline
        </h2>

        <div className="mt-4 space-y-4">
          {timeline.map(
            (
              item,
              index
            ) => (
              <div
                key={index}
                className="border-l border-red-500/50 pl-4"
              >
                <p className="text-xs font-bold text-red-300">
                  {item.time}
                </p>

                <p className="mt-1 text-sm text-white/70">
                  {
                    item.message
                  }
                </p>
              </div>
            )
          )}
        </div>
      </section>
    </>
  );
}