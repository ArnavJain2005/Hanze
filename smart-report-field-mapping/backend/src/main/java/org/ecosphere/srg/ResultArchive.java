package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * A ZIP of result files. Every index.json inside it is a catalogue, and only files named by a
 * catalogue can be opened. The ZIP stays in memory and nothing is written to disk.
 */
final class ResultArchive {
  record Listing(String entry, String label, String kind) {}

  private record Item(Listing listing, String catalogue) {}

  private static final int MAX_FILES = 300, MAX_FILE = 2_097_152, MAX_TOTAL = 20_971_520;

  private final Map<String, byte[]> files = new LinkedHashMap<>();
  private final Map<String, Item> items = new LinkedHashMap<>();

  private ResultArchive() {}

  static boolean isZip(byte[] b) {
    return b.length > 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4;
  }

  static ResultArchive read(byte[] bytes, Inputs inputs) {
    require(isZip(bytes), "Choose a ZIP file with an index.json inside.");
    var archive = new ResultArchive();
    archive.unpack(bytes);
    archive.files.keySet().stream()
        .filter(p -> p.equals("index.json") || p.endsWith("/index.json"))
        .sorted()
        .forEach(p -> archive.catalogue(p, inputs));
    require(
        !archive.items.isEmpty(),
        "No results found in this ZIP. It needs an index.json that lists the result files.");
    return archive;
  }

  private void unpack(byte[] bytes) {
    int total = 0, count = 0;
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        require(++count <= MAX_FILES, "This ZIP holds too many files (up to 300).");
        // Read every entry through the limits, so skipped files cannot hide a huge payload.
        byte[] data = zip.readNBytes(MAX_FILE + 1);
        total += data.length;
        require(
            data.length <= MAX_FILE && total <= MAX_TOTAL, "A file in this ZIP is too large.");
        String path = e.getName().replace('\\', '/');
        if (e.isDirectory() || !path.endsWith(".json") || path.startsWith("__MACOSX/")) continue;
        require(safe(path), "This ZIP contains an unsupported file path.");
        require(files.putIfAbsent(path, data) == null, "This ZIP names one file twice.");
      }
    } catch (IOException | IllegalArgumentException ex) {
      throw Problem.input("This ZIP could not be read. Create it again and retry.");
    }
  }

  private static boolean safe(String path) {
    return path.length() <= 240
        && !path.startsWith("/")
        && Arrays.stream(path.split("/", -1))
            .noneMatch(p -> p.isEmpty() || p.equals(".") || p.equals(".."));
  }

  private void catalogue(String path, Inputs inputs) {
    String folder = path.substring(0, path.length() - "index.json".length());
    for (var r : array(inputs.json(files.get(path)), "reports", 100)) {
      String file = str(r, "file"), entry = folder + file;
      require(safe(file) && files.containsKey(entry), "A result listed in index.json is missing.");
      var listing = new Listing(entry, str(r, "label"), str(r, "kind"));
      require(items.putIfAbsent(entry, new Item(listing, path)) == null, "A result is listed twice.");
    }
  }

  List<Listing> listing() {
    return items.values().stream().map(Item::listing).toList();
  }

  ReportingAdapter adapter(String entry, Inputs inputs) {
    if (entry == null || entry.isBlank())
      throw new Problem(422, "ENTRY_REQUIRED", "Choose one of the results in this ZIP.");
    var item = items.get(entry);
    require(item != null, "That result is not listed in this ZIP.");
    var chosen = inputs.json(files.get(entry));
    var others = new ArrayList<EvaluationMatcher.Sibling>();
    for (var other : items.values())
      if (other.catalogue().equals(item.catalogue())
          && other.listing().kind().equals(item.listing().kind()))
        others.add(
            other == item
                ? EvaluationMatcher.Sibling.reported(shortName(entry))
                : sibling(other.listing().entry(), inputs));
    String folder =
        item.catalogue().substring(0, item.catalogue().length() - "index.json".length());
    return new ReportingAdapter(
        chosen,
        new ReportingAdapter.Context(
            others, source -> source(folder, source, inputs), inputs.comparisonRate));
  }

  /** The result file a contract period names, relative to its catalogue, or null without it. */
  private JsonNode source(String folder, String path, Inputs inputs) {
    if (!safe(path) || !files.containsKey(folder + path)) return null;
    try {
      return inputs.json(files.get(folder + path));
    } catch (Problem unreadable) {
      return null; // Only the drawing needs this file, so the report goes on without it.
    }
  }

  /** The file name alone, or the whole path when another result in the ZIP has the same name. */
  private String shortName(String entry) {
    String name = entry.replaceFirst("^.*/", "");
    long uses = items.keySet().stream().filter(e -> e.replaceFirst("^.*/", "").equals(name)).count();
    return uses > 1 ? entry : name;
  }

  /** Another result only adds a comparison, so a damaged one never blocks the chosen one. */
  private EvaluationMatcher.Sibling sibling(String entry, Inputs inputs) {
    WorkBudget.check();
    try {
      return new EvaluationMatcher.Sibling(shortName(entry), inputs.json(files.get(entry)));
    } catch (Problem unreadable) {
      return EvaluationMatcher.Sibling.unreadable(shortName(entry));
    }
  }
}
