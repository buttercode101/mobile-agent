import { tool, type ToolSet } from "ai";
import { describe, expect, it, vi } from "vitest";
import { z } from "zod";

import { requiresPerCallApproval, wrapToolsWithApproval } from "@/modules/runtime/tool-approval";

describe("device action approval policy", () => {
  it("requires a fresh approval for every device tool call", () => {
    expect(requiresPerCallApproval("device")).toBe(true);
  });

  it("does not force per-call approval for unrelated tools", () => {
    expect(requiresPerCallApproval("read")).toBe(false);
    expect(requiresPerCallApproval("fetchPage")).toBe(false);
  });

  it("still asks for device approval when the conversation is in auto mode", async () => {
    const requestApproval = vi.fn(async () => "deny" as const);
    const device = tool({
      description: "test device tool",
      inputSchema: z.object({}),
      execute: async () => ({ executed: true }),
    });
    const wrapped = wrapToolsWithApproval(
      { device } as ToolSet,
      {
        mode: "auto",
        requestApproval,
      },
    );
    const result = await wrapped.device.execute?.({}, {} as never);
    expect(requestApproval).toHaveBeenCalledTimes(1);
    expect(result).toMatchObject({ denied: true });
  });

  it("does not add a mandatory approval to unrelated tools in auto mode", async () => {
    const requestApproval = vi.fn(async () => "deny" as const);
    const read = tool({
      description: "test read tool",
      inputSchema: z.object({}),
      execute: async () => ({ executed: true }),
    });
    const wrapped = wrapToolsWithApproval(
      { read } as ToolSet,
      {
        mode: "auto",
        requestApproval,
      },
    );
    const result = await wrapped.read.execute?.({}, {} as never);
    expect(requestApproval).not.toHaveBeenCalled();
    expect(result).toEqual({ executed: true });
  });
});
