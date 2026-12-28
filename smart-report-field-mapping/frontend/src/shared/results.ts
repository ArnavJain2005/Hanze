import type { Listing } from "../api.js";

const KINDS: Record<string, string> = {
  evaluation: "Several contract periods",
  single: "One contract period",
  ledger: "Dated payments only",
};
const kindName = (kind: string) => KINDS[kind] || kind;

export interface ListingGroup {
  kind: string;
  title: string;
  items: Listing[];
}
/** The results of a ZIP that match a search, by kind and in a fixed order of kinds. */
export function groupListings(listings: Listing[], search = ""): ListingGroup[] {
  const q = search.trim().toLowerCase();
  const found = listings.filter(
    (l) => !q || l.label.toLowerCase().includes(q) || kindName(l.kind).toLowerCase().includes(q),
  );
  const kinds = [...new Set([...Object.keys(KINDS), ...found.map((l) => l.kind)])];
  return kinds
    .map((kind) => ({
      kind,
      title: kindName(kind),
      items: found.filter((l) => l.kind === kind),
    }))
    .filter((g) => g.items.length);
}
