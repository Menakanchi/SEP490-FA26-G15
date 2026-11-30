import assert from "node:assert/strict";
import test from "node:test";
import { loadProduction } from "./helpers/load-production.mjs";

const { summarizeBaselineOutcomes } = await loadProduction("components/project/baselineGridData.ts");

test("an unrun variant cannot be hidden by a safe variant sharing the same grid cell", () => {
  assert.deepEqual(summarizeBaselineOutcomes(["SAFE", "NOT_RUN"]), { worst: "SAFE", missing: 1, incompleteSafe: true });
  assert.deepEqual(summarizeBaselineOutcomes(["SAFE", "SAFE"]), { worst: "SAFE", missing: 0, incompleteSafe: false });
  assert.deepEqual(summarizeBaselineOutcomes(["NOT_RUN"]), { worst: null, missing: 1, incompleteSafe: false });
  assert.deepEqual(summarizeBaselineOutcomes([]), { worst: null, missing: 0, incompleteSafe: false });
});

test("a known failure remains visible while missing variants are counted", () => {
  assert.deepEqual(summarizeBaselineOutcomes(["SAFE", "NOT_RUN", "COLLISION"]), { worst: "COLLISION", missing: 1, incompleteSafe: false });
  assert.deepEqual(summarizeBaselineOutcomes(["SAFE", "NOT_RUN", "UNCLASSIFIED"]), { worst: "UNCLASSIFIED", missing: 1, incompleteSafe: false });
});
