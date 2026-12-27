import { NextResponse } from "next/server";
import { prisma } from "../../../lib/prisma";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 10;

const CACHE_TTL_MS = 15_000;
const CHECK_TIMEOUT_MS = 4_000;

type HealthResult = {
  healthy: boolean;
  checkedAt: number;
};

let cachedResult: HealthResult | null = null;
let pendingCheck: Promise<HealthResult> | null = null;

async function checkDatabase(): Promise<HealthResult> {
  try {
    await prisma.$queryRaw`SELECT 1`;

    return {
      healthy: true,
      checkedAt: Date.now(),
    };
  } catch {
    return {
      healthy: false,
      checkedAt: Date.now(),
    };
  }
}

function getHealthResult(): Promise<HealthResult> {
  if (
    cachedResult &&
    Date.now() - cachedResult.checkedAt < CACHE_TTL_MS
  ) {
    return Promise.resolve(cachedResult);
  }

  if (pendingCheck) {
    return pendingCheck;
  }

  pendingCheck = checkDatabase()
    .then((result) => {
      cachedResult = result;
      return result;
    })
    .finally(() => {
      pendingCheck = null;
    });

  return pendingCheck;
}

async function getBoundedHealthResult(): Promise<HealthResult> {
  let timer: ReturnType<typeof setTimeout> | undefined;

  try {
    return await Promise.race([
      getHealthResult(),
      new Promise<HealthResult>((resolve) => {
        timer = setTimeout(() => {
          resolve({
            healthy: false,
            checkedAt: Date.now(),
          });
        }, CHECK_TIMEOUT_MS);
      }),
    ]);
  } finally {
    if (timer !== undefined) {
      clearTimeout(timer);
    }
  }
}

export async function GET() {
  const result = await getBoundedHealthResult();

  return NextResponse.json(
    {
      service: "myogun",
      status: result.healthy ? "healthy" : "unavailable",
    },
    {
      status: result.healthy ? 200 : 503,
      headers: {
        "Cache-Control": "no-store, max-age=0",
        "X-Content-Type-Options": "nosniff",
      },
    }
  );
}