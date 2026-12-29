// The words the screens use for parts of a report. The keys are the stable names that the
// server and saved designs use; only these labels are shown to people.

export const SECTION_NAMES: Record<string, string> = {
  actors: "Participants",
  npv: "Net value in today's money",
  cash: "Cash each year",
  trend: "Running total of that value",
  financials: "Money details",
  exchanges: "Money between parties",
  assumptions: "Assumptions",
  period: "Results for the contract period",
  activities: "Activities",
  inputs: "Numbers you entered",
  metrics: "Figures from your file",
  statement: "Income and costs",
  timeline: "Which model variant applies when",
  payments: "Every payment and its value today",
  balances: "Running cash balance",
  indicators: "Investment results",
  rates: "Value at each interest rate",
  returns: "Each participant at its own rate",
  comparison: "Compared with the other results",
};

export const CHART_KINDS: Record<string, string> = {
  line: "Line chart",
  grouped: "Grouped bars",
  bars: "Bar chart",
  timeline: "Timeline",
  pie: "Pie chart",
  diagram: "Diagram",
};

export const CHART_VERBS: Record<string, string> = {
  line: "draw line chart",
  grouped: "draw grouped bars",
  bars: "draw bar chart",
  timeline: "draw timeline",
  pie: "draw pie chart",
  diagram: "draw diagram",
};

export const TEXT_KINDS = { heading: "Heading", paragraph: "Paragraph" };

const CASH_SECTIONS = [
  "indicators",
  "statement",
  "balances",
  "payments",
  "rates",
  "timeline",
  "returns",
  "comparison",
];

/** Every section, in the order of the full report. */
export const ALL_SECTIONS = [
  "actors",
  "npv",
  "metrics",
  "period",
  "cash",
  "trend",
  "financials",
  "exchanges",
  "assumptions",
  "activities",
  "inputs",
  ...CASH_SECTIONS,
];

/** The section that holds the main result of a file. */
const RESULTS = ["npv", "metrics", "period", "indicators", "statement"];
export const mainSection = (offered: string[]) => offered.find((k) => RESULTS.includes(k));

export interface Goal {
  id: string;
  text: string;
}
/** What a report can be for, given the sections and participants of the file. */
export function goalsFor(offered: string[], participants: number): Goal[] {
  const explains = ["assumptions", "inputs", "financials", "payments"];
  return [
    { id: "summary", text: "Give a short summary" },
    ...(participants > 1 ? [{ id: "compare", text: "Compare participants side by side" }] : []),
    ...(offered.some((k) => explains.includes(k))
      ? [{ id: "detail", text: "Explain each figure" }]
      : []),
  ];
}
/** The sections that suit a goal, in order. */
export function sectionsForGoal(goal: string, offered: string[]): string[] {
  const result = mainSection(offered);
  const preferred =
    goal === "detail"
      ? [
          "actors",
          result,
          "cash",
          "trend",
          "exchanges",
          "assumptions",
          "financials",
          "activities",
          "inputs",
          ...CASH_SECTIONS,
        ]
      : goal === "compare"
        ? ["actors", result, "cash", "returns", "comparison"]
        : [result];
  return [...new Set(preferred)].filter(
    (k): k is string => !!k && (k === "actors" || offered.includes(k)),
  );
}
