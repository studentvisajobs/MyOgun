import { NextResponse } from "next/server";
import { prisma } from "@/lib/prisma";
import { getCurrentUser } from "@/lib/auth";
import { GuardianRecipientService } from "@/lib/services/GuardianRecipientService";

export const dynamic = "force-dynamic";

const headers = {
  "Cache-Control": "no-store, private",
};

export async function GET() {
  try {
    const user = await getCurrentUser();

    if (!user) {
      return NextResponse.json(
        { error: "Login required." },
        { status: 401, headers }
      );
    }

    const guardianIds =
      await GuardianRecipientService.getAuthorizedGuardianIds(
        user.id
      );

    const guardians =
      guardianIds.length > 0
        ? await prisma.user.findMany({
            where: {
              id: { in: guardianIds },
            },
            select: {
              id: true,
              name: true,
              phone: true,
            },
          })
        : [];

    const contacts = guardians
      .filter((guardian) => {
        const phone = guardian.phone
          .replace(/[^\d+]/g, "");

        return /^\+[1-9]\d{6,14}$/.test(phone);
      })
      .map((guardian) => ({
        id: guardian.id,
        name: guardian.name || "Guardian",
        phone: guardian.phone.replace(/[^\d+]/g, ""),
      }));

    return NextResponse.json(
      {
        success: true,
        userId: user.id,
        savedAt: new Date().toISOString(),
        contacts,
      },
      { headers }
    );
  } catch (error) {
    console.error(
      "Fetch offline guardian contacts error:",
      error
    );

    return NextResponse.json(
      {
        error: "Failed to fetch guardian contacts.",
      },
      { status: 500, headers }
    );
  }
}