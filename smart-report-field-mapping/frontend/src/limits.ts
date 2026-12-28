import type { Limits } from "./api";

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
