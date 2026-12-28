import type { Mapping } from "../mapping.js";
import type { Receipt, ViewChoice } from "../api.js";
import { LatestRequest } from "../shared/latest.js";

/** Everything one report is made from, fixed at the moment the author asks for it. */
export interface ReportRequest {
  readonly model: File;
  readonly template: File;
  readonly actors: readonly string[];
  readonly locale: string;
  readonly mapping?: Mapping;
  readonly view: Readonly<ViewChoice>;
  /** The revision of the workspace that these inputs show. */
  readonly revision: number;
  readonly filename: string;
}
/** A finished report with its PDF. */
export interface GeneratedReport {
  readonly id: string;
  readonly revision: number;
  readonly filename: string;
  readonly pdfUrl: string;
  /** When the server forgets the preview. The PDF is already in the browser. */
  readonly expiresAt: number;
}
export interface ReportServer {
  generate(request: ReportRequest, signal: AbortSignal): Promise<Receipt>;
  pdf(id: string, signal: AbortSignal): Promise<Blob>;
}

/**
 * Makes reports and keeps the last one that worked. A failed or cancelled attempt leaves that
 * report as it is, and a report always knows which revision of the design it shows.
 */
export class ReportGenerationService {
  current?: GeneratedReport;
  /** Whether the PDF of the current report has been saved to disk. */
  downloaded = false;
  private readonly request = new LatestRequest();

  constructor(
    private readonly server: ReportServer,
    private readonly urls: Pick<typeof URL, "createObjectURL" | "revokeObjectURL"> = URL,
    private readonly now: () => number = Date.now,
  ) {}

  get pending(): boolean {
    return this.request.pending;
  }
  /** False when the attempt was cancelled or replaced. */
  async make(request: ReportRequest): Promise<boolean> {
    const result = await this.request.run(async (signal) => {
      const receipt = await this.server.generate(request, signal);
      return { receipt, pdf: await this.server.pdf(receipt.id, signal) };
    });
    if (!result.current) return false;
    const { receipt, pdf } = result.value;
    this.release();
    this.current = {
      id: receipt.id,
      revision: request.revision,
      filename: request.filename,
      pdfUrl: this.urls.createObjectURL(pdf),
      expiresAt: Date.parse(receipt.expiresAt),
    };
    this.downloaded = false;
    return true;
  }
  /** Whether the report shows this revision of the workspace. */
  shows(revision: number): boolean {
    return this.current?.revision === revision;
  }
  get expired(): boolean {
    return !!this.current && this.now() >= this.current.expiresAt;
  }
  cancel(): void {
    this.request.cancel();
  }
  /** Drops the report and frees its PDF. */
  clear(): void {
    this.cancel();
    this.release();
    this.current = undefined;
    this.downloaded = false;
  }
  private release(): void {
    if (this.current) this.urls.revokeObjectURL(this.current.pdfUrl);
  }
}
