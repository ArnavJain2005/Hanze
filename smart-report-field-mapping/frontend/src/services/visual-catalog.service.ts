import type { VisualCatalog, VisualOption } from "../api.js";
import { LatestRequest } from "../shared/latest.js";

/** One question to the server, with a key that says what it depends on. */
export interface CatalogQuestion {
  key: string;
  ask: (signal: AbortSignal) => Promise<VisualCatalog>;
}
/** What the catalog needs from the report design. */
export interface CatalogHost {
  /** The charts and tables for the current draft, or undefined when there is no draft. */
  draft(): CatalogQuestion | undefined;
  /** The same for a report with every section, so the palette can offer more charts. */
  everything(): CatalogQuestion | undefined;
  /** Takes over an answer. True when the draft changed because of it and must be asked again. */
  apply(answer: VisualCatalog, recommend: boolean): boolean;
  applyEverything(options: VisualOption[]): void;
  empty(): void;
  failed(error: unknown): void;
  /** Something changed that the screen shows. */
  changed(): void;
}

/** Changes made close together are checked once. */
export const CATALOG_DELAY = 250;
/** Tables may join the draft once or twice; more rounds would mean the server never settles. */
const MAX_ROUNDS = 4;

/**
 * Asks which charts and tables fit the report. Every change makes a running check out of date at
 * once, so a late answer can never replace newer choices.
 */
export class VisualCatalogService {
  private readonly main = new LatestRequest();
  private readonly extra = new LatestRequest();
  private timer?: ReturnType<typeof setTimeout>;
  private recommend = false;
  private running?: Promise<void>;
  private extraKey = "";

  constructor(
    private readonly host: CatalogHost,
    private readonly delay = CATALOG_DELAY,
  ) {}

  get pending(): boolean {
    return this.timer !== undefined || this.main.pending;
  }
  /** Checks again soon. Any check that still runs is about an older draft. */
  refresh(recommend = false): void {
    this.main.cancel();
    this.recommend ||= recommend;
    clearTimeout(this.timer);
    this.timer = setTimeout(() => void this.start(), this.delay);
  }
  /** Forgets every check, for another file or when the screen closes. */
  reset(): void {
    clearTimeout(this.timer);
    this.timer = undefined;
    this.main.cancel();
    this.extra.cancel();
    this.recommend = false;
    this.extraKey = "";
    this.running = undefined;
  }
  /** Waits until the choices have been checked. Reports are made from checked choices only. */
  async settle(): Promise<void> {
    if (this.timer !== undefined) this.start();
    await this.running;
  }
  /** Checks now and lets the caller deal with a failure. */
  async checkNow(recommend = false): Promise<void> {
    clearTimeout(this.timer);
    this.timer = undefined;
    this.recommend ||= recommend;
    await this.check();
  }
  private start(): Promise<void> {
    clearTimeout(this.timer);
    this.timer = undefined;
    this.running = this.check().catch((e) => {
      this.host.failed(e);
      this.host.changed();
    });
    return this.running;
  }
  private async check(): Promise<void> {
    void this.checkEverything();
    const recommend = this.recommend;
    for (let round = 0; round < MAX_ROUNDS; round++) {
      const question = this.host.draft();
      if (!question) {
        this.main.cancel();
        this.host.empty();
        break;
      }
      const answer = await this.main.run(question.ask);
      if (!answer.current) return;
      this.recommend = false;
      if (!this.host.apply(answer.value, recommend && round === 0)) break;
    }
    this.host.changed();
  }
  private async checkEverything(): Promise<void> {
    const question = this.host.everything();
    if (!question || question.key === this.extraKey) return;
    this.extraKey = question.key;
    try {
      const answer = await this.extra.run(question.ask);
      if (!answer.current) return;
      this.host.applyEverything(answer.value.visuals);
      this.host.changed();
    } catch {
      // The palette still lists the charts that fit the tables already in the report.
      this.extraKey = "";
    }
  }
}
