import type { Limits } from "./api.js";

/**
 * The limits of the server. The page asks for them when it starts and uses this copy until the
 * answer arrives. A backend test keeps both equal.
 */
export const LIMITS: Limits = {
  modelBytes: 2_097_152,
  layoutBytes: 65_536,
  layoutLines: 120,
  lineCharacters: 480,
  settingsCharacters: 1600,
  visuals: 6,
  singleTables: 40,
  measures: 60,
  chartMeasures: 12,
  chartParticipants: 32,
  keyCharacters: 200,
  titleCharacters: 120,
  captionCharacters: 240,
  diagramCharacters: 40_000,
  mappingCharacters: 20_000,
};

/** Takes over what the server says. Anything that is not a sensible number is ignored. */
export function useLimits(answer: Partial<Limits>): void {
  for (const key of Object.keys(LIMITS) as (keyof Limits)[]) {
    const value = answer[key];
    if (typeof value === "number" && Number.isInteger(value) && value > 0) LIMITS[key] = value;
  }
}
