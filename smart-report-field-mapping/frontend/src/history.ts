// Pure immutable Undo/Redo history stack for report editing.
// Works identically across Blocks and List views and across full-layout actions
// such as "Make my report now".

export interface HistoryState<T> {
  past: T[];
  future: T[];
  limit: number;
}

export function createHistory<T>(limit = 50): HistoryState<T> {
  return { past: [], future: [], limit };
}

export function canUndo<T>(state: HistoryState<T>): boolean {
  return state.past.length > 0;
}

export function canRedo<T>(state: HistoryState<T>): boolean {
  return state.future.length > 0;
}

/** Records a snapshot before a change and clears the redo branch. */
export function pushHistory<T>(
  state: HistoryState<T>,
  snapshot: T,
): HistoryState<T> {
  const past = [...state.past, snapshot].slice(-state.limit);
  return { past, future: [], limit: state.limit };
}

/** Steps back one snapshot, pushing the current state onto the redo branch. */
export function undoHistory<T>(
  state: HistoryState<T>,
  current: T,
): { state: HistoryState<T>; snapshot?: T } {
  if (!state.past.length) return { state };
  const past = state.past.slice(0, -1);
  const snapshot = state.past[state.past.length - 1];
  const future = [...state.future, current].slice(-state.limit);
  return {
    state: { past, future, limit: state.limit },
    snapshot,
  };
}

/** Steps forward one snapshot, pushing the current state onto the undo branch. */
export function redoHistory<T>(
  state: HistoryState<T>,
  current: T,
): { state: HistoryState<T>; snapshot?: T } {
  if (!state.future.length) return { state };
  const future = state.future.slice(0, -1);
  const snapshot = state.future[state.future.length - 1];
  const past = [...state.past, current].slice(-state.limit);
  return {
    state: { past, future, limit: state.limit },
    snapshot,
  };
}
