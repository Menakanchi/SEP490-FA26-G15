export type BaselineCellOutcome = "COLLISION" | "NEAR_MISS" | "FALSE_BRAKING" | "SAFE" | "UNCLASSIFIED" | "NOT_RUN";

export const BASELINE_OUTCOME_SEVERITY: Record<BaselineCellOutcome, number> = {
  COLLISION: 5, NEAR_MISS: 4, FALSE_BRAKING: 3, UNCLASSIFIED: 2, SAFE: 1, NOT_RUN: 0,
};

/** Grouping multiple variants must not hide an unfinished variant behind a SAFE result. */
export function summarizeBaselineOutcomes(outcomes: BaselineCellOutcome[]) {
  const missing = outcomes.filter(outcome => outcome === "NOT_RUN").length;
  const known = outcomes.filter(outcome => outcome !== "NOT_RUN");
  const worst = known.reduce<BaselineCellOutcome | null>((current, outcome) =>
    current === null || BASELINE_OUTCOME_SEVERITY[outcome] > BASELINE_OUTCOME_SEVERITY[current] ? outcome : current, null);
  return { worst, missing, incompleteSafe: missing > 0 && worst === "SAFE" };
}
