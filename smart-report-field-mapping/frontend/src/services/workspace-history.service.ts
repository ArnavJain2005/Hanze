import {
  HistoryState,
  canRedo,
  canUndo,
  createHistory,
  pushHistory,
  redoHistory,
  undoHistory,
} from "../history.js";

/** How many steps back the report design keeps. */
export const HISTORY_STEPS = 50;

/**
 * Undo and redo for one document. Typing in one field counts as one step: edits that pass the
 * same group name join the step that the first of them started.
 */
export class WorkspaceHistory<T> {
  private state: HistoryState<T>;
  private group = "";

  constructor(private readonly limit = HISTORY_STEPS) {
    this.state = createHistory(limit);
  }
  get canUndo() {
    return canUndo(this.state);
  }
  get canRedo() {
    return canRedo(this.state);
  }
  /** Keeps the state from before a change. `now` is only read when a new step starts. */
  remember(now: () => T, group = ""): void {
    if (group && group === this.group) return;
    this.group = group;
    this.state = pushHistory(this.state, now());
  }
  undo(now: T): T | undefined {
    return this.step(undoHistory(this.state, now));
  }
  redo(now: T): T | undefined {
    return this.step(redoHistory(this.state, now));
  }
  clear(): void {
    this.group = "";
    this.state = createHistory(this.limit);
  }
  /** The next edit starts a new step, also in the same field. */
  endGroup(): void {
    this.group = "";
  }
  /** The steps themselves, to put them back when a larger action fails. */
  capture(): HistoryState<T> {
    return this.state;
  }
  restore(state: HistoryState<T>): void {
    this.group = "";
    this.state = state;
  }
  private step(result: { state: HistoryState<T>; snapshot?: T }): T | undefined {
    this.group = "";
    this.state = result.state;
    return result.snapshot;
  }
}
