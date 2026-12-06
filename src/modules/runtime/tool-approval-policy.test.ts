import { describe, expect, it } from "vitest";

import { requiresPerCallApproval } from "@/modules/runtime/tool-approval";

describe("device action approval policy", () => {
  it("requires a fresh approval for every device tool call", () => {
    expect(requiresPerCallApproval("device")).toBe(true);
  });

  it("does not force per-call approval for unrelated tools", () => {
    expect(requiresPerCallApproval("read")).toBe(false);
    expect(requiresPerCallApproval("fetchPage")).toBe(false);
  });
});
