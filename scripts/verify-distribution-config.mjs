import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";

const expected = {
  direct: "com.buttercode.mobileagent.direct",
  play: "com.buttercode.mobileagent",
};

for (const [distribution, applicationId] of Object.entries(expected)) {
  const output = execFileSync("pnpm", ["exec", "expo", "config", "--json"], {
    encoding: "utf8",
    env: { ...process.env, MOBILE_AGENT_DISTRIBUTION: distribution },
    stdio: ["ignore", "pipe", "pipe"],
  });
  const config = JSON.parse(output);
  assert.equal(config.android?.package, applicationId, distribution + " application id");
  assert.equal(config.extra?.distribution, distribution, distribution + " distribution marker");
}

console.log("Distribution configuration passed: direct and Play builds use distinct application IDs.");
