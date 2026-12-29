// Pure error-formatting and client-side file validation helpers.
// Keeps plain-English messages separate from raw server details so users see what
// happened and what to do next while technical details remain inspectable.

import { LIMITS } from "./limits.js";

interface ApiErrorLike {
  status: number;
  message: string;
  code?: string;
}

function isApiError(err: unknown): err is ApiErrorLike {
  return (
    typeof err === "object" &&
    err !== null &&
    "status" in err &&
    typeof (err as { status: unknown }).status === "number"
  );
}


export interface FriendlyError {
  summary: string;
  nextStep: string;
  technical: string;
  code: string;
  retryable: boolean;
}

export type ErrorContext = "upload" | "template" | "generate" | "general";

export function validateModelFile(file: {
  name: string;
  size: number;
}): FriendlyError | null {
  const name = (file.name || "").trim();
  if (!/\.(json|zip)$/i.test(name)) {
    return {
      summary: "This file type is not supported.",
      nextStep: "Choose a .json data file or a .zip of Ecosphere results.",
      technical: "Expected a file ending in .json or .zip.",
      code: "UNSUPPORTED_TYPE",
      retryable: false,
    };
  }
  if (file.size === 0) {
    return {
      summary: "This file is empty.",
      nextStep: "Choose a saved data file that contains your results.",
      technical: "File size is 0 bytes.",
      code: "EMPTY_FILE",
      retryable: false,
    };
  }
  if (file.size > LIMITS.modelBytes) {
    const mb = (file.size / (1024 * 1024)).toFixed(1);
    return {
      summary: "This file is larger than the 2 MB limit.",
      nextStep: "Choose a smaller file, or export a single result instead of a large archive.",
      technical: `File size is ${mb} MB (limit is 2 MB / ${LIMITS.modelBytes} bytes).`,
      code: "UPLOAD_LIMIT",
      retryable: false,
    };
  }
  return null;
}

export function validateTemplateFile(file: {
  name: string;
  size: number;
}): FriendlyError | null {
  const name = (file.name || "").trim();
  if (!/\.(srg|txt)$/i.test(name)) {
    return {
      summary: "This is not a report design file.",
      nextStep: "Choose a saved design ending in .srg (or a plain text .txt file).",
      technical: "Expected a file ending in .srg or .txt.",
      code: "UNSUPPORTED_TYPE",
      retryable: false,
    };
  }
  if (file.size === 0) {
    return {
      summary: "This design file is empty.",
      nextStep: "Choose a saved .srg design, or pick sections on screen.",
      technical: "Template file size is 0 bytes.",
      code: "EMPTY_FILE",
      retryable: false,
    };
  }
  if (file.size > LIMITS.layoutBytes) {
    return {
      summary: "This design file is too large.",
      nextStep: "Choose a .srg file under 64 KB, or build the design on screen.",
      technical: `Template size is ${file.size} bytes (limit is ${LIMITS.layoutBytes} bytes).`,
      code: "UPLOAD_LIMIT",
      retryable: false,
    };
  }
  return null;
}

function classifyInvalidInput(
  raw: string,
  context: ErrorContext,
): { summary: string; nextStep: string } {
  const lower = raw.toLowerCase();
  if (lower.includes("invalid json") || lower.includes("parser limit") || lower.includes("trailing content")) {
    return {
      summary: "This file could not be read as JSON.",
      nextStep: "Check that the file was exported completely and is valid JSON, then upload it again.",
    };
  }
  if (lower.includes("zip") || lower.includes("index.json") || lower.includes("archive")) {
    return {
      summary: "This ZIP file does not match an Ecosphere results archive.",
      nextStep: "Choose a ZIP exported with an index.json file, or upload a single JSON result file.",
    };
  }
  if (
    lower.includes("template") ||
    lower.includes("unknown block") ||
    lower.includes("placeholder") ||
    lower.includes("!visual") ||
    lower.includes("!layout") ||
    lower.includes("line ")
  ) {
    return {
      summary: "This report design does not match the current data file.",
      nextStep: "Edit the design text to fix the line shown in Technical details, or pick sections on screen.",
    };
  }
  if (lower.includes("visualization") || lower.includes("chart")) {
    return {
      summary: "One of the charts in this design cannot be drawn for these choices.",
      nextStep: "Change the design on screen to update the sections and charts, then try again.",
    };
  }
  if (lower.includes("table") && lower.includes("not available")) {
    return {
      summary: "A single table in this design is no longer available.",
      nextStep: "Change the design on screen or re-select the missing participant, then try again.",
    };
  }
  if (lower.includes("actor") || lower.includes("participant") || lower.includes("selection")) {
    return {
      summary: "Check the selected participants.",
      nextStep: "Select at least one participant from this file and try again.",
    };
  }
  if (lower.includes("derived") || lower.includes("value object") || lower.includes("unit of measurement")) {
    return {
      summary: "This model file is missing calculated results.",
      nextStep: "Upload an export that already contains calculated results rather than an empty model.",
    };
  }
  if (context === "template") {
    return {
      summary: "This report design could not be opened.",
      nextStep: "Choose a valid .srg file saved by this app, or pick sections on screen.",
    };
  }
  if (context === "generate") {
    return {
      summary: "The report could not be created with the current choices.",
      nextStep: "Check your design, selected participants and figures, then try again.",
    };
  }
  return {
    summary: "This file could not be used.",
    nextStep: "Check that it is a supported JSON or Ecosphere ZIP file, or try one of the example files.",
  };
}

export function formatError(
  err: unknown,
  context: ErrorContext = "general",
): FriendlyError {
  if (isApiError(err)) {
    const raw = err.message || `Server returned status ${err.status}.`;
    const code = err.code || `HTTP_${err.status}`;
    const technical = err.code ? `${err.code} (${err.status}): ${raw}` : `HTTP ${err.status}: ${raw}`;
    switch (err.code) {
      case "UPLOAD_LIMIT":
        return {
          summary: "This file is too large.",
          nextStep:
            context === "template"
              ? "Choose a design file under 64 KB."
              : "Choose a data file under 2 MB.",
          technical,
          code,
          retryable: false,
        };
      case "BAD_REQUEST":
        return {
          summary: "The request was incomplete.",
          nextStep: "Choose your file again and retry.",
          technical,
          code,
          retryable: true,
        };
      case "ENTRY_REQUIRED":
        return {
          summary: "Choose a result from the ZIP first.",
          nextStep: "Pick one of the listed results to open it.",
          technical,
          code,
          retryable: false,
        };
      case "BUSY":
        return {
          summary: "Two reports are already being created.",
          nextStep: "Wait a few seconds, then try again.",
          technical,
          code,
          retryable: true,
        };
      case "REPORT_LIMIT":
        return {
          summary: "This report is too large to store locally.",
          nextStep: "Remove a few sections or charts, then try again.",
          technical,
          code,
          retryable: false,
        };
      case "REPORT_GONE":
        return {
          summary: "This preview has expired.",
          nextStep: "Generate the report again to get a fresh preview and PDF.",
          technical,
          code,
          retryable: true,
        };
      case "WORK_TIMEOUT":
        return {
          summary: "Preparing this report took too long.",
          nextStep: "Choose fewer participants, sections or charts, then try again.",
          technical,
          code,
          retryable: true,
        };
      case "PDF_TIMEOUT":
        return {
          summary: "Creating the PDF took too long.",
          nextStep: "Try again, or remove some sections or charts to make the report smaller.",
          technical,
          code,
          retryable: true,
        };
      case "PDF_FAILED":
      case "PDF_UNAVAILABLE":
      case "INTERRUPTED":
        return {
          summary: "The PDF could not be created right now.",
          nextStep: "Try again. If this keeps happening, check the terminal where the Java app is running.",
          technical,
          code,
          retryable: true,
        };
      case "REPORT_ERROR":
        return {
          summary: "The local server ran into a problem.",
          nextStep: "Try again, or check the terminal where the Java app is running.",
          technical,
          code,
          retryable: true,
        };
      case "INVALID_INPUT": {
        const mapped = classifyInvalidInput(raw, context);
        return { ...mapped, technical, code, retryable: false };
      }
      default: {
        if (err.status === 413) {
          return {
            summary: "This file is too large.",
            nextStep: "Choose a smaller file and try again.",
            technical,
            code,
            retryable: false,
          };
        }
        if (err.status >= 500) {
          return {
            summary: "The local server could not complete this request.",
            nextStep: "Try again, or check that the Java app is running properly.",
            technical,
            code,
            retryable: true,
          };
        }
        const mapped = classifyInvalidInput(raw, context);
        return { ...mapped, technical, code, retryable: false };
      }
    }
  }

  if (err instanceof TypeError) {
    return {
      summary: "Cannot reach the local report server.",
      nextStep: "Check that the Java app is still running in its terminal, then try again.",
      technical: err.message || "Network request failed.",
      code: "NETWORK_ERROR",
      retryable: true,
    };
  }

  const msg = err instanceof Error ? err.message : String(err || "Unknown error");
  if (/failed to fetch|networkerror|load failed|fetch/i.test(msg)) {
    return {
      summary: "Cannot reach the local report server.",
      nextStep: "Check that the Java app is still running in its terminal, then try again.",
      technical: msg,
      code: "NETWORK_ERROR",
      retryable: true,
    };
  }
  return {
    summary: "Something went wrong.",
    nextStep: "Try the action again. If it keeps failing, check Technical details.",
    technical: msg,
    code: "CLIENT_ERROR",
    retryable: true,
  };
}
