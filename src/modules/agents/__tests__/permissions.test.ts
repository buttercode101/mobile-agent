import { describe, expect, it } from "vitest";

import {
  filterToolsByAgentPermissions,
  SUBAGENT_DEFAULT_DENIED_TOOL_NAMES,
} from "@/modules/agents/permissions";
import { NATIVE_AGENTS, PLAN_AGENT_NAME } from "@/modules/agents/registry";

describe("device actor agent permissions", () => {
  it("removes device control from Plan mode", () => {
    const planAgent = NATIVE_AGENTS.find((agent) => agent.name === PLAN_AGENT_NAME)!;
    const tools = { device: { execute: () => true }, read: { execute: () => true } };
    const filtered = filterToolsByAgentPermissions(tools, planAgent, {});
    expect(filtered).not.toHaveProperty("device");
    expect(filtered).toHaveProperty("read");
  });

  it("denies device control to subagents unless explicitly granted", () => {
    expect(SUBAGENT_DEFAULT_DENIED_TOOL_NAMES.has("device")).toBe(true);
  });
});
