/** How long a link stays valid after the browser was asked to save it. */
const LINK_LIFE = 30_000;

/** Asks the browser to save a link under a name. */
export function saveLink(url: string, name: string): void {
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
}
export function saveFile(file: File): void {
  const url = URL.createObjectURL(file);
  saveLink(url, file.name);
  setTimeout(() => URL.revokeObjectURL(url), LINK_LIFE);
}
