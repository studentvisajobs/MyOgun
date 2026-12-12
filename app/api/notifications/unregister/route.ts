import { NextResponse } from "next/server";
import { getCurrentUser } from "@/lib/auth";
import { prisma } from "@/lib/prisma";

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

    const token =
      typeof body?.token === "string"
        ? body.token.trim()
        : "";

    if (!token || token.length > 4096) {
      return NextResponse.json(
        { error: "Valid push token required." },
        { status: 400 }
      );
    }

    await prisma.pushToken.deleteMany({
      where: {
        userId: user.id,
        token,
      },
    });

    return NextResponse.json({
      success: true,
    });
  } catch (error) {
    console.error("Push token removal failed:", error);

    return NextResponse.json(
      { error: "Unable to unregister device." },
      { status: 500 }
    );
  }
}