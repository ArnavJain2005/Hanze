/** The example files that come with the app. */
export interface Example {
  id: string;
  title: string;
  detail: string;
  url: string;
  filename: string;
  mime: string;
}
export const EXAMPLES: readonly Example[] = [
  {
    id: "vpp",
    title: "Energy business case",
    detail: "Virtual power plant over five years with five participants (JSON)",
    url: "/examples/vpp.json",
    filename: "vpp.json",
    mime: "application/json",
  },
  {
    id: "hvac",
    title: "HVAC model",
    detail: "Single contract period with multiple actors and market segments (JSON)",
    url: "/examples/hvac.json",
    filename: "hvac.json",
    mime: "application/json",
  },
  {
    id: "cash-flow",
    title: "Cash flow results",
    detail: "Five Ecosphere evaluations in a ZIP with all five cash flow charts",
    url: "/examples/cash-flow-results.zip",
    filename: "cash-flow-results.zip",
    mime: "application/zip",
  },
];
