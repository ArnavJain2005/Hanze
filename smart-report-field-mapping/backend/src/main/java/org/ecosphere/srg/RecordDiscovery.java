package org.ecosphere.srg;

import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Structural discovery only. Field meanings are confirmed by the operator. */
final class RecordDiscovery {
  record Field(
      String key,
      String sample,
      boolean numeric,
      boolean vector,
      boolean periodLike,
      int present) {}

  record Group(String path, int count, List<Field> fields) {}

  record Leaf(JsonNode value, String pointer) {}

  record Item(String pointer, Map<String, Leaf> local, Item parent) {
    Leaf lookup(String key) {
      for (Item i = this; i != null; i = i.parent) {
        if (key.startsWith("^")) key = key.substring(1);
        else return i.local.get(key);
      }
      return null;
    }
  }

  private static final class Stats {
    int present;
    boolean numeric = true, periodLike = true, vector;
    String sample;
  }

  final Map<String, List<Item>> groups = new LinkedHashMap<>();
  private int visits;

  RecordDiscovery(JsonNode root) {
    if (root.isObject()) {
      if (dictionary(root)) {
        var it = root.fields();
        while (it.hasNext()) {
          var e = it.next();
          String location = "/" + e.getKey().replace("~", "~0").replace("/", "~1");
          item(e.getValue(), "${key}", location, null);
          groups
              .get("${key}")
              .getLast()
              .local
              .put(
                  "@key",
                  new Leaf(
                      com.fasterxml.jackson.databind.node.TextNode.valueOf(e.getKey()), location));
        }
      } else item(root, "$", "", null);
    } else if (records(root)) collect(root, "$[]", "", null);
    require(!groups.isEmpty(), "Choose JSON containing an object or a list of records.");
  }

  static boolean decimal(JsonNode n) {
    return n.isNumber()
        || n.isTextual() && n.textValue().matches("-?(0|[1-9][0-9]{0,14})(\\.[0-9]{1,12})?");
  }

  // Only date-shaped text can suggest a period without a matching field name.
  private static boolean periodLabel(JsonNode node) {
    return node.isTextual()
        && node.textValue()
            .matches(
                "(?i)(?:[1-9][0-9]{3}[-/ ]?(?:Q[1-4]|(?:0[1-9]|1[0-2])(?:[-/](?:0[1-9]|[12][0-9]|3[01]))?)"
                    + "|Q[1-4][- ]?[1-9][0-9]{3}"
                    + "|(?:0[1-9]|1[0-2])[-/][1-9][0-9]{3}"
                    + "|(?:19|20)[0-9]{2})");
  }

  private boolean records(JsonNode n) {
    if (!n.isArray() || n.isEmpty()) return false;
    for (var v : n) if (!v.isObject()) return false;
    return true;
  }

  private void collect(JsonNode array, String path, String ptr, Item parent) {
    require(array.size() <= 2000, "Record collections are limited to 2,000 rows.");
    for (int i = 0; i < array.size(); i++) item(array.get(i), path, ptr + "/" + i, parent);
  }

  private void item(JsonNode obj, String path, String ptr, Item parent) {
    WorkBudget.check();
    var rows = groups.computeIfAbsent(path, k -> new ArrayList<>());
    require(groups.size() <= 64 && rows.size() < 2000, "Too many record collections or rows.");
    var item = new Item(ptr, new LinkedHashMap<>(), parent);
    rows.add(item);
    walk(obj, "", path, ptr, item);
  }

  private void walk(JsonNode obj, String local, String path, String ptr, Item item) {
    var it = obj.fields();
    while (it.hasNext()) {
      require(++visits <= 48000, "File has too many fields for interactive mapping.");
      var e = it.next();
      var v = e.getValue();
      String k = e.getKey().replace("~", "~0").replace("/", "~1");
      String field = local + "/" + k,
          actual = ptr + "/" + k,
          pattern = path + "/" + k.replace("[", "~2").replace("{", "~3");
      if (v.isObject()) {
        if (dictionary(v)) {
          var members = v.fields();
          while (members.hasNext()) {
            var member = members.next();
            String memberKey = member.getKey();
            var memberPtr = actual + "/" + memberKey.replace("~", "~0").replace("/", "~1");
            item(member.getValue(), pattern + "{key}", memberPtr, item);
            var dictRows = groups.get(pattern + "{key}");
            dictRows
                .getLast()
                .local
                .put(
                    "@key",
                    new Leaf(
                        com.fasterxml.jackson.databind.node.TextNode.valueOf(memberKey),
                        memberPtr));
          }
        } else walk(v, field, pattern, actual, item);
      } else if (records(v)) collect(v, pattern + "[]", actual, item);
      else if (v.isTextual() || v.isNumber() || vector(v)) {
        require(item.local.size() < 160, "Too many fields in a record.");
        item.local.put(field, new Leaf(v, actual));
      }
    }
  }

  private boolean dictionary(JsonNode v) {
    if (v.size() < 2 || v.size() > 2000) return false;
    Set<String> common = null;
    for (var child : v) {
      if (!child.isObject()) return false;
      Set<String> keys = new HashSet<>();
      child.fieldNames().forEachRemaining(keys::add);
      if (common == null) common = keys;
      else common.retainAll(keys);
      if (common.isEmpty()) return false;
    }
    return true;
  }

  private boolean vector(JsonNode v) {
    if (!v.isArray() || v.isEmpty() || v.size() > 24) return false;
    for (var x : v) if (!x.isTextual() && !x.isNumber()) return false;
    return true;
  }

  List<Group> describe() {
    var result = new ArrayList<Group>();
    int inspected = 0;
    for (var entry : groups.entrySet()) {
      var stats = new LinkedHashMap<String, Stats>();
      for (var row : entry.getValue()) {
        String prefix = "";
        for (var item = row; item != null; item = item.parent) {
          for (var e : item.local.entrySet()) {
            require(++inspected <= 250000, "Input is too large for field discovery.");
            var s = stats.computeIfAbsent(prefix + e.getKey(), k -> new Stats());
            var n = e.getValue().value;
            if (s.present++ == 0) {
              s.vector = n.isArray();
              var first = n.isArray() ? n.get(0) : n;
              String raw = first.asText();
              s.sample = raw.substring(0, Math.min(48, raw.length())) + (n.isArray() ? " …" : "");
            }
            if (s.vector != n.isArray()) s.numeric = false;
            if (n.isArray()) {
              for (var x : n) {
                s.numeric &= decimal(x);
                s.periodLike &= periodLabel(x);
              }
            } else {
              s.numeric &= decimal(n);
              s.periodLike &= periodLabel(n);
            }
          }
          prefix += "^";
        }
      }
      if (stats.entrySet().stream()
          .noneMatch(e -> e.getKey().startsWith("/") && e.getValue().numeric)) continue;
      var fields =
          stats.entrySet().stream()
              .map(
                  e -> {
                    var v = e.getValue();
                    return new Field(
                        e.getKey(), v.sample, v.numeric, v.vector, v.periodLike, v.present);
                  })
              .toList();
      result.add(new Group(entry.getKey(), entry.getValue().size(), fields));
    }
    require(
        !result.isEmpty(), "No numeric fields or short numeric series found in record objects.");
    return result;
  }
}
