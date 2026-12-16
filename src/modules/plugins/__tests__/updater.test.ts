import { beforeEach, describe, expect, it, vi } from "vitest";

import type { PluginConfig } from "@/core/types/app-state";
import type { Repositories } from "@/core/db/repositories/types";

const { fetchPluginFromUrl } = vi.hoisted(() => ({
  fetchPluginFromUrl: vi.fn<() => Promise<string>>(),
}));

vi.mock("../import", () => ({ fetchPluginFromUrl }));
vi.mock("../plugin-files", () => ({ writePluginFile: vi.fn() }));

import { writePluginFile } from "../plugin-files";
import { checkPluginUpdates } from "../updater";

const plugin: PluginConfig = {
  author: null,
  createdAt: "2026-01-01T00:00:00.000Z",
  description: "Weather helpers",
  enabled: true,
  filePath: "plugins/weather-tools.js",
  id: "plugin/weather-tools",
  lastError: null,
  lastUpdateCheck: null,
  name: "Weather Tools",
  options: null,
  requiredSecrets: [],
  sourceUrl: "https://example.com/weather-tools.js",
  updatedAt: "2026-01-01T00:00:00.000Z",
  version: "1.0.0",
};

function createRepositories(current: PluginConfig = plugin) {
  const update = vi.fn(async () => undefined);
  const repositories = {
    pluginRepository: {
      listEnabled: vi.fn(async () => [current]),
      update,
    },
  } as unknown as Repositories;

  return { repositories, update };
}

beforeEach(() => {
  vi.clearAllMocks();
});

describe("checkPluginUpdates", () => {
  it("reports a newer version without replacing executable plugin code", async () => {
    fetchPluginFromUrl.mockResolvedValue(
      '// @mobile-agent-plugin {"name":"Weather Tools","version":"2.0.0"}\nmodule.exports = {};',
    );
    const { repositories, update } = createRepositories();

    await checkPluginUpdates(repositories);

    expect(update).toHaveBeenCalledOnce();
    expect(update).toHaveBeenCalledWith(
      plugin.id,
      expect.objectContaining({
        lastError: expect.stringContaining("Update available (v2.0.0)"),
        lastUpdateCheck: expect.any(String),
      }),
    );
    expect(update.mock.calls[0][1]).not.toHaveProperty("version");
    expect(writePluginFile).not.toHaveBeenCalled();
  });

  it("clears a stale update notice when the remote version is not newer", async () => {
    fetchPluginFromUrl.mockResolvedValue(
      '// @mobile-agent-plugin {"name":"Weather Tools","version":"1.0.0"}\nmodule.exports = {};',
    );
    const { repositories, update } = createRepositories({
      ...plugin,
      lastError: "Update available (v2.0.0).",
    });

    await checkPluginUpdates(repositories);

    expect(update).toHaveBeenCalledWith(
      plugin.id,
      expect.objectContaining({
        lastError: null,
        lastUpdateCheck: expect.any(String),
      }),
    );
    expect(writePluginFile).not.toHaveBeenCalled();
  });

  it("rejects a remote manifest that resolves to a different plugin ID", async () => {
    fetchPluginFromUrl.mockResolvedValue(
      '// @mobile-agent-plugin {"name":"Different Plugin","version":"9.0.0"}\nmodule.exports = {};',
    );
    const { repositories, update } = createRepositories();

    await checkPluginUpdates(repositories);

    expect(update).toHaveBeenCalledWith(
      plugin.id,
      expect.objectContaining({
        lastError: "Update skipped: plugin ID mismatch",
      }),
    );
    expect(writePluginFile).not.toHaveBeenCalled();
  });

  it("does not check a plugin again before the daily interval expires", async () => {
    const { repositories, update } = createRepositories({
      ...plugin,
      lastUpdateCheck: new Date().toISOString(),
    });

    await checkPluginUpdates(repositories);

    expect(fetchPluginFromUrl).not.toHaveBeenCalled();
    expect(update).not.toHaveBeenCalled();
  });
});
