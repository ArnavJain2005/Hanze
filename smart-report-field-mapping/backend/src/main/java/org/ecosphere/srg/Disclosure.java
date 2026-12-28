package org.ecosphere.srg;

import java.util.*;
import java.util.regex.Pattern;

/**
 * The last check before a report leaves the server: the finished page must not identify a
 * participant who was left out. The adapters already remove those participants; this check catches
 * what a person typed into a title, a caption or a diagram.
 *
 * <p>It fails closed. Image data, the style sheet and markup names are no text, so they are left
 * out of the search. All other attribute values stay in, because alternative texts name what a
 * picture shows.
 */
final class Disclosure {
  private static final Pattern IMAGE = Pattern.compile("data:image/[a-z+]+;base64,[A-Za-z0-9+/=]*");
  private static final Pattern STYLE = Pattern.compile("(?s)<style>.*?</style>");
  private static final Pattern LOOK = Pattern.compile("\\s(?:class|style)=\"[^\"<>]*\"");
  private static final Pattern MARKUP = Pattern.compile("</?[a-z][a-z0-9]*|(?<=[\"\\s])[a-z][a-z-]*(?==\")");

  /** Up to this length a name only counts as a whole word: "Ann" is not in "Annual". */
  private static final int SHORT = 5;

  /** Kinds of participant, which say nothing about one of them. */
  private static final Set<String> KINDS = Set.of("actor", "market segment", "participant");

  private Disclosure() {}

  static void check(List<Actor> actors, Set<String> selection, boolean mapped, String html) {
    String text = null;
    var shown = new HashSet<String>();
    for (var a : actors)
      if (selection.contains(a.id())) {
        shown.add(a.name().toLowerCase(Locale.ROOT));
        shown.add(a.role().toLowerCase(Locale.ROOT));
      }
    for (var a : actors) {
      if (selection.contains(a.id())) continue;
      if (text == null) text = readable(html);
      for (String s : List.of(a.id(), a.name(), a.role())) {
        String word = s.toLowerCase(Locale.ROOT);
        // A label shared with a selected participant is no secret, and a row number is no name.
        if (word.length() < 3
            || shown.contains(word)
            || KINDS.contains(word) && s.equals(a.role())
            || mapped && s.matches("[0-9]+")) continue;
        if (found(text, Renderer.escape(s).toLowerCase(Locale.ROOT), s.length() <= SHORT))
          throw Problem.input(
              "A template or visible model label identifies an excluded actor. Revise"
                  + " the label or selection.");
      }
    }
  }

  /** What a reader or a screen reader can meet in the page, in lower case. */
  static String readable(String html) {
    String s = IMAGE.matcher(html).replaceAll("");
    s = STYLE.matcher(s).replaceAll(" ");
    s = LOOK.matcher(s).replaceAll(" ");
    return MARKUP.matcher(s).replaceAll(" ").toLowerCase(Locale.ROOT);
  }

  private static boolean found(String text, String word, boolean whole) {
    for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
      if (!whole) return true;
      int end = at + word.length();
      boolean open = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
      boolean closed = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
      if (open && closed) return true;
    }
    return false;
  }
}
