let registrationPaused = false;

const pendingRegistrations = new Set<Promise<void>>();

export function resumePushRegistration() {
  registrationPaused = false;
}

export function isPushRegistrationPaused() {
  return registrationPaused;
}

export async function runPushRegistration(
  operation: () => Promise<void>
) {
  if (registrationPaused) return;

  const pending = Promise.resolve().then(operation);

  pendingRegistrations.add(pending);

  try {
    await pending;
  } finally {
    pendingRegistrations.delete(pending);
  }
}

export async function pausePushRegistration() {
  registrationPaused = true;

  await Promise.allSettled(
    Array.from(pendingRegistrations)
  );
}