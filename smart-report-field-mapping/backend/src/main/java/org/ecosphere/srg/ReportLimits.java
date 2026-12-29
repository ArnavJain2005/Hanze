package org.ecosphere.srg;

/**
 * The limits that the server and the user interface both follow. The server checks them; the user
 * interface reads them from {@code /api/limits}, so that a design it saves is one the server takes.
 *
 * <p>These are safety ceilings, not settings. The byte limits that an operator may lower are in
 * application.properties.
 */
final class ReportLimits {
  /** Participants in one report, and in every file format the app reads. */
  static final int PARTICIPANTS = 32;

  static final int REPORT_CELLS = 3000;
  static final int MAPPING_CHARACTERS = 20_000;

  // Layout files.
  static final int LAYOUT_LINES = 120, LINE_CHARACTERS = 480, SETTINGS_CHARACTERS = 1600;
  static final int VISUALS = 6, SINGLE_TABLES = 40, MEASURES = 60;
  static final int CHART_MEASURES = 12, KEY_CHARACTERS = 200;
  static final int TITLE_CHARACTERS = 120, CAPTION_CHARACTERS = 240;

  private ReportLimits() {}

  /** What the user interface needs to check a design before it is saved or sent. */
  record View(
      int modelBytes,
      int layoutBytes,
      int layoutLines,
      int lineCharacters,
      int settingsCharacters,
      int visuals,
      int singleTables,
      int measures,
      int chartMeasures,
      int chartParticipants,
      int keyCharacters,
      int titleCharacters,
      int captionCharacters,
      int diagramCharacters,
      int mappingCharacters) {}

  static View view(int modelBytes, int layoutBytes) {
    return new View(
        modelBytes,
        layoutBytes,
        LAYOUT_LINES,
        LINE_CHARACTERS,
        SETTINGS_CHARACTERS,
        VISUALS,
        SINGLE_TABLES,
        MEASURES,
        CHART_MEASURES,
        PARTICIPANTS,
        KEY_CHARACTERS,
        TITLE_CHARACTERS,
        CAPTION_CHARACTERS,
        E3Diagram.MAX_JSON,
        MAPPING_CHARACTERS);
  }
}
