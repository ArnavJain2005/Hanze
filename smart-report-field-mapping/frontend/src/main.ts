import { provideZonelessChangeDetection } from "@angular/core";
import { bootstrapApplication } from "@angular/platform-browser";
import { Workspace } from "./app/workspace.component";

bootstrapApplication(Workspace, {
  providers: [provideZonelessChangeDetection()],
}).catch(() => {
  document.body.textContent = "The report workspace could not start. Reload the page.";
});
