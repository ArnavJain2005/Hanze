import { RequestError } from "../api.js";
import type { Inspection, Listing } from "../api.js";
import type { Group, Mapping } from "../mapping.js";

export interface ModelServer {
  inspect(file: File, mapping?: Mapping, entry?: string, signal?: AbortSignal): Promise<Inspection>;
  catalogue(file: File, signal?: AbortSignal): Promise<Listing[]>;
  fields(file: File, signal?: AbortSignal): Promise<Group[]>;
}
/** A file the app could read, or could read after one more choice. */
export type OpenedFile =
  | { kind: "ready"; file: File; info: Inspection }
  | { kind: "results"; file: File; listings: Listing[] }
  | { kind: "fields"; file: File; groups: Group[] };

/**
 * Reads a data file. It changes nothing in the workspace, so the work there is safe until the
 * new file has been read without errors.
 */
export async function openModel(
  server: ModelServer,
  file: File,
  signal?: AbortSignal,
): Promise<OpenedFile> {
  if (/\.zip$/i.test(file.name))
    return { kind: "results", file, listings: await server.catalogue(file, signal) };
  try {
    return { kind: "ready", file, info: await server.inspect(file, undefined, undefined, signal) };
  } catch (e) {
    if (!(e instanceof RequestError) || e.code !== "MAPPING_REQUIRED") throw e;
    return { kind: "fields", file, groups: await server.fields(file, signal) };
  }
}
