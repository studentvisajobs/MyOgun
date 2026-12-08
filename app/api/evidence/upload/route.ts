import { NextResponse } from "next/server";
import { getCurrentUser } from "@/lib/auth";

export async function POST() {
  const user = await getCurrentUser();

  if (!user) {
    return NextResponse.json(
      { error: "Login required." },
      { status: 401 }
    );
  }

  return NextResponse.json(
    {
      error: "Media evidence uploads are temporarily unavailable. You can still submit an incident report."
    },
    { status: 503 }
  );
}