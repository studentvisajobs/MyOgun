import { NextResponse } from "next/server";
import { getCurrentUser } from "@/lib/auth";
import { prisma } from "@/lib/prisma";
import { distanceInMeters } from "@/lib/location/distance";
import { NotificationService as PushNotificationService } from "@/lib/notifications/NotificationService";

export async function POST(req: Request) {
  try {
    const user = await getCurrentUser();

    if (!user) {
      return NextResponse.json(
        { error: "Login required." },
        { status: 401 }
      );
    }

    const body = await req.json();
    const incidentId = String(body.incidentId || "");
    const latitude = body.latitude;
    const longitude = body.longitude;

    if (
      !incidentId ||
      typeof latitude !== "number" ||
      typeof longitude !== "number" ||
      !Number.isFinite(latitude) ||
      !Number.isFinite(longitude) ||
      Math.abs(latitude) > 90 ||
      Math.abs(longitude) > 180
    ) {
      return NextResponse.json(
        { error: "Valid incident ID and coordinates are required." },
        { status: 400 }
      );
    }

    const incident = await prisma.incident.findFirst({
      where: {
        id: incidentId,
        status: {
          in: ["PENDING", "VERIFIED", "CRITICAL", "RESPONDING"],
        },
      },
      select: {
        id: true,
        title: true,
        area: true,
        localGovernment: true,
        latitude: true,
        longitude: true,
        status: true,
      },
    });

    if (!incident) {
      return NextResponse.json({
        success: true,
        notified: false,
      });
    }

    const distance = distanceInMeters(
      latitude,
      longitude,
      incident.latitude,
      incident.longitude
    );

    if (!Number.isFinite(distance) || distance > 1000) {
      return NextResponse.json({
        success: true,
        notified: false,
      });
    }

    const level = distance <= 500 ? "critical" : "danger";

    const location =
      incident.area ||
      incident.localGovernment ||
      "your current location";

    const distanceText =
      distance < 1000
        ? `${Math.round(distance)}m`
        : `${(distance / 1000).toFixed(1)}km`;

    const title =
      level === "critical"
        ? "DANGER VERY CLOSE"
        : "Nearby Danger";

    const reportLabel =
      incident.status === "PENDING"
        ? "Unverified report"
        : "Reported incident";

    const message =
      `${reportLabel}: ${incident.title}, approximately ` +
      `${distanceText} away near ${location}. Stay alert.`;

    const notification = await prisma.$transaction(async (tx) => {
      const lockKey = `nearby-danger:${user.id}`;

      await tx.$executeRaw`
        SELECT pg_advisory_xact_lock(
          hashtextextended(${lockKey}, 0)
        )
      `;

      const recent = await tx.notification.findFirst({
        where: {
          userId: user.id,
          incidentId: incident.id,
          channel: "EMERGENCY",
          title,
          createdAt: {
            gte: new Date(Date.now() - 30 * 60 * 1000),
          },
        },
        select: { id: true },
      });

      if (recent) return null;

      return tx.notification.create({
        data: {
          userId: user.id,
          incidentId: incident.id,
          title,
          message,
          channel: "EMERGENCY",
          pushStatus: "SENDING",
          pushAttempts: 1,
          lastAttemptAt: new Date(),
        },
      });
    });

    if (!notification) {
      return NextResponse.json({
        success: true,
        notified: false,
        duplicate: true,
      });
    }

    let pushAccepted = false;

    try {
      const result = await PushNotificationService.notifyUser(
        user.id,
        title,
        message,
        `/incidents/${incident.id}`
      );

      pushAccepted = result.successCount > 0;
    } catch (pushError) {
      console.error("Nearby danger push error:", pushError);
    }

    await prisma.notification.updateMany({
      where: {
        id: notification.id,
        pushStatus: "SENDING",
      },
      data: {
        pushStatus: pushAccepted ? "SENT" : "FAILED",
        pushSentAt: pushAccepted ? new Date() : null,
      },
    });

    return NextResponse.json({
      success: true,
      notified: true,
      pushAccepted,
    });
  } catch (error) {
    console.error("Nearby danger notification error:", error);

    return NextResponse.json(
      { error: "Unable to send nearby danger notification." },
      { status: 500 }
    );
  }
}