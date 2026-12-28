import { Component, Input } from "@angular/core";

export type IconName =
  | "settings"
  | "up"
  | "down"
  | "close"
  | "flag"
  | "grip"
  | "undo"
  | "redo"
  | "check"
  | "alert"
  | "upload"
  | "file"
  | "download"
  | "refresh"
  | "plus"
  | "chevron"
  | "split"
  | "join"
  | "edit"
  | "eye"
  | "search"
  | "sliders";

/** Small offline inline SVG icon set. Always decorative; host controls keep accessible names. */
@Component({
  selector: "srg-icon",
  standalone: true,
  template: `
    <svg
      [attr.width]="size"
      [attr.height]="size"
      viewBox="0 0 20 20"
      fill="none"
      stroke="currentColor"
      stroke-width="1.75"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      focusable="false"
      class="srg-icon"
    >
      @switch (name) {
        @case ("settings") {
          <circle cx="10" cy="10" r="2.75" />
          <path d="M10 2.5v2M10 15.5v2M2.5 10h2M15.5 10h2M4.7 4.7l1.4 1.4M13.9 13.9l1.4 1.4M15.3 4.7l-1.4 1.4M6.1 13.9l-1.4 1.4" />
        }
        @case ("up") {
          <path d="M10 15.5V4.5M5.5 9l4.5-4.5L14.5 9" />
        }
        @case ("down") {
          <path d="M10 4.5v11M5.5 11l4.5 4.5 4.5-4.5" />
        }
        @case ("close") {
          <path d="M5.5 5.5l9 9M14.5 5.5l-9 9" />
        }
        @case ("flag") {
          <path d="M5 17V3.5" />
          <path d="M5 4h9.5l-2 3.5 2 3.5H5" fill="currentColor" fill-opacity="0.22" />
        }
        @case ("grip") {
          <circle cx="7.5" cy="5.5" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="12.5" cy="5.5" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="7.5" cy="10" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="12.5" cy="10" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="7.5" cy="14.5" r="1.15" fill="currentColor" stroke="none" />
          <circle cx="12.5" cy="14.5" r="1.15" fill="currentColor" stroke="none" />
        }
        @case ("undo") {
          <path d="M7 5L3.5 8.5 7 12" />
          <path d="M4 8.5h7.5a4 4 0 0 1 0 8H9" />
        }
        @case ("redo") {
          <path d="M13 5l3.5 3.5L13 12" />
          <path d="M16 8.5H8.5a4 4 0 0 0 0 8H11" />
        }
        @case ("check") {
          <path d="M4.5 10.5l3.5 3.5 7.5-8" />
        }
        @case ("alert") {
          <circle cx="10" cy="10" r="7.5" />
          <path d="M10 6.5v4.5M10 13.8h.01" />
        }
        @case ("upload") {
          <path d="M10 13V4M6.5 7.5L10 4l3.5 3.5" />
          <path d="M3.5 13.5v2a1 1 0 0 0 1 1h11a1 1 0 0 0 1-1v-2" />
        }
        @case ("file") {
          <path d="M5.5 2.5h6l3.5 3.5v11.5h-9.5z" />
          <path d="M11.5 2.5V6H15" />
        }
        @case ("download") {
          <path d="M10 4v9M6.5 9.5L10 13l3.5-3.5" />
          <path d="M3.5 14v1.5a1 1 0 0 0 1 1h11a1 1 0 0 0 1-1V14" />
        }
        @case ("refresh") {
          <path d="M15.5 10a5.5 5.5 0 1 1-1.4-3.7" />
          <path d="M15.5 3.5v3.5H12" />
        }
        @case ("plus") {
          <path d="M10 4.5v11M4.5 10h11" />
        }
        @case ("chevron") {
          <path d="M7.5 5l5 5-5 5" />
        }
        @case ("split") {
          <rect x="3" y="3.5" width="14" height="4.5" rx="1" />
          <rect x="3" y="12" width="14" height="4.5" rx="1" />
        }
        @case ("join") {
          <rect x="3" y="4" width="14" height="12" rx="1.5" />
          <path d="M7 10h6" />
        }
        @case ("edit") {
          <path d="M13.5 3.5l3 3-9 9H4.5v-3z" />
        }
        @case ("eye") {
          <path d="M2.5 10s3-5 7.5-5 7.5 5 7.5 5-3 5-7.5 5-7.5-5-7.5-5z" />
          <circle cx="10" cy="10" r="2.2" />
        }
        @case ("search") {
          <circle cx="9" cy="9" r="5.5" />
          <path d="M13.2 13.2L17 17" />
        }
        @case ("sliders") {
          <path d="M3.5 6h13M3.5 10h13M3.5 14h13" />
          <circle cx="7" cy="6" r="1.7" fill="var(--surface, #fff)" />
          <circle cx="13" cy="10" r="1.7" fill="var(--surface, #fff)" />
          <circle cx="8.5" cy="14" r="1.7" fill="var(--surface, #fff)" />
        }
      }
    </svg>
  `,
})
export class SrgIcon {
  @Input({ required: true }) name!: IconName;
  @Input() size = 16;
}
