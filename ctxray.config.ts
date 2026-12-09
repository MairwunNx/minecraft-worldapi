import { defineConfig } from "@mairwunnx/ctxray";

export default defineConfig({
  harnesses: {
    "claude-code": {},
    codex: {},
    "gemini-cli": {},
    opencode: {},
    "cursor-cli": {},
  },
  policies: [
    // Codex reads at most 32 KiB of AGENTS.md, about 8,000 tokens.
    { id: "rules-budget", maxTokens: { rules: 8_000 } },
    // The starting context L4 measured on 2026-12-09, plus about 20 %.
    { id: "context-claude-code", harnesses: ["claude-code"], maxTokens: { total: 37_500 } },
    { id: "context-codex", harnesses: ["codex"], maxTokens: { total: 20_500 } },
    { id: "context-gemini-cli", harnesses: ["gemini-cli"], maxTokens: { total: 26_500 } },
    { id: "context-opencode", harnesses: ["opencode"], maxTokens: { total: 18_500 } },
  ],
});
