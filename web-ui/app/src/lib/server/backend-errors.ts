import { error } from '@sveltejs/kit';
import { BackendError } from './backend';

/**
 * Runs a BFF call and answers a BackendError with its own status and message (503 when Microcks is unreachable), so a
 * screen can tell "unknown" from "backend down" instead of getting a generic 500.
 */
export async function orBackendError<T>(call: () => Promise<T>): Promise<T> {
  try {
    return await call();
  } catch (e) {
    if (e instanceof BackendError) error(e.status, e.message);
    throw e;
  }
}
