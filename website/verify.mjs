import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(resolve(root, "index.html"), "utf8");
const css = readFileSync(resolve(root, "styles.css"), "utf8");
const js = readFileSync(resolve(root, "app.js"), "utf8");

assert.match(html, /<title>[^<]+<\/title>/, "Page title is required");
assert.match(html, /name="description"/, "SEO description is required");
assert.match(html, /name="viewport"/, "Responsive viewport is required");
assert.match(html, /rel="canonical"/, "Canonical URL is required");
assert.match(html, /https:\/\/mobile-agent-site-butters-projects-ad226a08\.vercel\.app/, "Canonical and social URLs must use the verified project domain");
assert.match(html, /property="og:image"/, "Social preview image is required");
assert.ok(!html.includes("https://github.com/buttercode101/mobile-agent/releases"), "Do not link to an empty releases page");
assert.equal((html.match(/<h1\b/g) ?? []).length, 1, "Exactly one primary heading is required");
assert.match(html, /aria-label="Primary navigation"/, "Primary navigation needs an accessible name");

const ids = [...html.matchAll(/\bid="([^"]+)"/g)].map((match) => match[1]);
assert.equal(ids.length, new Set(ids).size, "HTML ids must be unique");
const idSet = new Set(ids);

for (const match of html.matchAll(/\b(?:href|src)="([^"]+)"/g)) {
  const targetUrl = match[1];
  if (targetUrl.startsWith("#") && targetUrl.length > 1) {
    assert.ok(idSet.has(targetUrl.slice(1)), "Broken in-page link: " + targetUrl);
  } else if (targetUrl.startsWith("/") && !targetUrl.startsWith("//")) {
    const target = resolve(root, targetUrl.slice(1));
    assert.ok(existsSync(target), "Missing local asset: " + targetUrl);
  }
}

for (const match of html.matchAll(/<a\b([^>]*)>/g)) {
  const attrs = match[1];
  if (/target="_blank"/.test(attrs)) {
    assert.match(attrs, /rel="[^"]*noreferrer[^"]*"/, "New-tab links must use noreferrer");
  }
}

for (const match of html.matchAll(/<button\b([^>]*)>/g)) {
  assert.match(match[1], /aria-label=/, "Icon-only buttons must have accessible names");
}

assert.match(css, /@media\s*\(max-width:\s*650px\)/, "Mobile breakpoint is required");
assert.match(css, /@media\s*\(max-width:\s*370px\)/, "Narrow-phone breakpoint is required");
assert.match(css, /prefers-reduced-motion/, "Reduced-motion preference must be respected");
assert.match(css, /:focus-visible/, "Keyboard focus indicator is required");
assert.doesNotMatch(html + css, /fonts\.googleapis\.com|fonts\.gstatic\.com/, "Landing page must not depend on third-party font requests");
assert.match(js, /aria-expanded/, "Mobile navigation must expose its expanded state");
assert.match(js, /event\.key === "Escape"/, "Escape must close mobile navigation");
assert.match(html, /id="year"/, "Footer year placeholder is required");

console.log("Website validation passed: metadata, anchors, local assets, external-link safety, keyboard accessibility, responsive breakpoints and reduced motion.");
