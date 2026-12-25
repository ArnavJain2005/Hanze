// Pure helper to build a safe Windows/cross-platform PDF filename from a report title.

const RESERVED = /^(con|prn|aux|nul|com[1-9]|lpt[1-9])$/i;
const ILLEGAL = /[<>:"/\\|?*\u0000-\u001f\u007f]+/g;

export function pdfFilename(title: string): string {
  const cleaned = (title || "")
    .replace(/\.pdf$/i, "")
    .replace(ILLEGAL, " ")
    .replace(/\s+/g, " ")
    .replace(/^[.\s]+|[.\s]+$/g, "")
    .slice(0, 80)
    .replace(/[.\s]+$/g, "");

  if (!cleaned) return "smart-report.pdf";
  const safe = RESERVED.test(cleaned) ? cleaned + "-report" : cleaned;
  return safe + ".pdf";
}
