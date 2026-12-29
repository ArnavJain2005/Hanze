/** The outcome of one request: its answer, or word that a newer request replaced it. */
export type Outcome<T> = { current: true; value: T } | { current: false };

/**
 * Keeps only the newest request of one kind. Starting a request cancels the one before it,
 * and an answer or error that still arrives late is reported as out of date, never applied.
 */
export class LatestRequest {
  private seq = 0;
  private controller?: AbortController;

  get pending(): boolean {
    return !!this.controller;
  }
  async run<T>(work: (signal: AbortSignal) => Promise<T>): Promise<Outcome<T>> {
    this.cancel();
    const seq = this.seq;
    const controller = new AbortController();
    this.controller = controller;
    try {
      const value = await work(controller.signal);
      return seq === this.seq ? { current: true, value } : { current: false };
    } catch (e) {
      if (seq !== this.seq) return { current: false };
      throw e;
    } finally {
      if (this.controller === controller) this.controller = undefined;
    }
  }
  /** Makes a running request out of date without starting another one. */
  cancel(): void {
    this.seq++;
    this.controller?.abort();
    this.controller = undefined;
  }
}
