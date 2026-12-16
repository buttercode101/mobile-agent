import type { Repositories } from "@/core/db/repositories/types";
import { fetchPluginFromUrl } from "./import";
import { manifestToId, parsePluginManifest } from "./manifest";

const UPDATE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000;

function parseVersion(version: string): number[] {
  return version.split(".").map((part) => {
    const num = parseInt(part, 10);
    return Number.isNaN(num) ? 0 : num;
  });
}

function isNewerVersion(remote: string, local: string): boolean {
  const remoteParts = parseVersion(remote);
  const localParts = parseVersion(local);
  const length = Math.max(remoteParts.length, localParts.length);

  for (let i = 0; i < length; i++) {
    const r = remoteParts[i] ?? 0;
    const l = localParts[i] ?? 0;
    if (r > l) return true;
    if (r < l) return false;
  }

  return false;
}

function shouldCheck(lastCheck: string | null): boolean {
  if (!lastCheck) return true;
  const elapsed = Date.now() - new Date(lastCheck).getTime();
  return elapsed > UPDATE_CHECK_INTERVAL_MS;
}

/**
 * Check remote plugin manifests without replacing executable code.
 *
 * Plugins run in the app's JavaScript runtime, not an isolated sandbox, so a
 * background update must never silently replace code the user approved.
 * Applying an update requires an explicit re-import from the trusted source.
 *
 * Update-check state is deliberately kept separate from lastError: that field
 * belongs to plugin runtime/load failures and is recalculated during hydration.
 */
export async function checkPluginUpdates(repositories: Repositories) {
  const plugins = await repositories.pluginRepository.listEnabled();
  const updatable = plugins.filter(
    (plugin) => plugin.sourceUrl && shouldCheck(plugin.lastUpdateCheck),
  );

  if (updatable.length === 0) return;

  await Promise.allSettled(
    updatable.map(async (plugin) => {
      const checkedAt = new Date().toISOString();

      try {
        const source = await fetchPluginFromUrl(plugin.sourceUrl!);
        const result = parsePluginManifest(source);

        if (!result.ok) {
          console.warn(`[plugin:${plugin.id}] Update check failed: ${result.error}`);
          await repositories.pluginRepository.update(plugin.id, {
            lastUpdateCheck: checkedAt,
          });
          return;
        }

        const remoteId = manifestToId(result.manifest);
        if (remoteId !== plugin.id) {
          console.warn(`[plugin:${plugin.id}] Update skipped: plugin ID mismatch`);
          await repositories.pluginRepository.update(plugin.id, {
            lastUpdateCheck: checkedAt,
          });
          return;
        }

        if (isNewerVersion(result.manifest.version, plugin.version)) {
          console.info(
            `[plugin:${plugin.id}] Version ${result.manifest.version} is available. Review the source and re-import manually to apply it.`,
          );
        }

        // A background check never writes plugin source or changes its version.
        await repositories.pluginRepository.update(plugin.id, {
          lastUpdateCheck: checkedAt,
        });
      } catch (error) {
        const message = error instanceof Error ? error.message : String(error);
        console.warn(`[plugin:${plugin.id}] Update check failed: ${message}`);
        await repositories.pluginRepository.update(plugin.id, {
          lastUpdateCheck: checkedAt,
        });
      }
    }),
  );
}
