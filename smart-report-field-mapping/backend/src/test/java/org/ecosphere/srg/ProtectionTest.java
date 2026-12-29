package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** Privacy, limits, clean-up and the answers of the local API. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class ProtectionTest {
  @Autowired MockMvc api;
  @Autowired ServletWebServerApplicationContext server;
  @Autowired Environment settings;

  // --- participants who were left out --------------------------------------------------------

  private static final List<Actor> PEOPLE =
      List.of(
          new Actor("one", "Harbour", "Member", ""),
          new Actor("two", "Ann", "Owner", ""),
          new Actor("three", "Westerveld", "Broker", ""));

  private static void check(String html) {
    Disclosure.check(PEOPLE, Set.of("one"), false, html);
  }

  @Test
  void aShortNameInsideAnotherWordOrInImageDataIsNoDisclosure() {
    check("<p class=\"ann\">Annual planning by Harbour</p>");
    check("<img src=\"data:image/png;base64,AAAannBBBwesterveldCCC+/=\" alt=\"Harbour\"/>");
    check("<style>.owner{color:red}</style><p>Member</p>");
  }

  @Test
  void aNameInTextOrInAnAlternativeTextIsRefusedWithoutRepeatingIt() {
    for (var html :
        List.of(
            "<p>Report for Ann.</p>",
            "<p>(ANN)</p>",
            "<img src=\"data:image/png;base64,AAAA\" alt=\"Bars: Ann 4\"/>",
            "<p>the Westervelder group</p>",
            "<td>three</td>")) {
      var p = assertThrows(Problem.class, () -> check(html), html);
      assertFalse(p.getMessage().contains("Ann") || p.getMessage().contains("Westerveld"));
    }
  }

  // --- API answers ---------------------------------------------------------------------------

  private static MockMultipartFile part(String name, String file, byte[] data) {
    return new MockMultipartFile(name, file, "application/octet-stream", data);
  }

  @Test
  void htmlAndPdfCarryThePrivacyHeaders() throws Exception {
    var receipt =
        api.perform(
                multipart("/api/reports")
                    .file(part("model", "vpp.json", bytes("vpp.json")))
                    .file(part("template", "l.srg", "# T\n{{> npv}}".getBytes())))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
    String base = "/api/reports/" + INPUTS.json(receipt).get("id").asText();
    for (var kind : List.of("/html", "/pdf"))
      api.perform(get(base + kind))
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", "no-store"))
          .andExpect(header().string("Referrer-Policy", "no-referrer"))
          .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    api.perform(get(base + "/html"))
        .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.startsWith("sandbox; default-src 'none'")));
    api.perform(get("/api/reports/not-an-id/html")).andExpect(status().isBadRequest());
  }

  @Test
  void theSceneEndpointStopsReadingAtItsLimitAndAnswersSafely() throws Exception {
    api.perform(post("/api/e3value/scene").contentType("application/json").content(" ".repeat(80_001)))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("UPLOAD_LIMIT"));
    for (var body : List.of("", "[]", "{", "null", "{\"nodes\":{}}"))
      api.perform(post("/api/e3value/scene").contentType("application/json").content(body))
          .andExpect(status().isUnprocessableEntity())
          .andExpect(jsonPath("$.message").isNotEmpty());
  }

  @Test
  void theServerStaysLocalAndUsesTheThreadLimit() {
    assertEquals("127.0.0.1", settings.getProperty("server.address"));
    var tomcat =
        (org.springframework.boot.web.embedded.tomcat.TomcatWebServer) server.getWebServer();
    var handler =
        (org.apache.coyote.AbstractProtocol<?>) tomcat.getTomcat().getConnector().getProtocolHandler();
    assertEquals(20, handler.getMaxThreads());
  }

  /** The user interface starts with a copy of the limits; it must be the same copy. */
  @Test
  void theUserInterfaceKnowsTheSameLimits() throws Exception {
    var body = api.perform(get("/api/limits")).andExpect(status().isOk()).andReturn().getResponse();
    var served = new TreeMap<String, Long>();
    new ObjectMapper()
        .readTree(body.getContentAsString())
        .fields()
        .forEachRemaining(e -> served.put(e.getKey(), e.getValue().longValue()));
    var source = Files.readString(Path.of("..", "frontend", "src", "limits.ts"));
    var known = new TreeMap<String, Long>();
    var m = Pattern.compile("(?m)^  (\\w+): ([0-9_]+),$").matcher(source);
    while (m.find()) known.put(m.group(1), Long.parseLong(m.group(2).replace("_", "")));
    assertEquals(served, known);
  }

  // --- time and clean-up ---------------------------------------------------------------------

  @Test
  void workBeforeThePdfHasATimeLimit() throws Exception {
    var m = INPUTS.model(bytes("vpp.json"));
    var p =
        assertThrows(
            Problem.class,
            () ->
                WorkBudget.run(
                    0, () -> new Renderer(1200000).render(m.project(m.selection(null)), "# T\n{{> npv}}", "en-GB")));
    assertEquals("WORK_TIMEOUT", p.code);
    // The limit belongs to that one task: the next one on this thread starts afresh.
    WorkBudget.check();
    assertEquals("done", WorkBudget.run(5, () -> "done"));
  }

  @Test
  void aRefusedReportGivesItsSlotBack() throws Exception {
    for (int i = 0; i < 5; i++)
      api.perform(
              multipart("/api/reports")
                  .file(part("model", "x.json", "{}".getBytes()))
                  .file(part("template", "l.srg", "# T\n{{> npv}}".getBytes())))
          .andExpect(status().isUnprocessableEntity());
  }

  private static Set<Path> leftovers() throws Exception {
    try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
      return files
          .filter(f -> f.getFileName().toString().startsWith("srg-report-"))
          .collect(Collectors.toSet());
    }
  }

  /** Other tests make PDFs too, so only folders that stay behind count. */
  private static void nothingStays(Set<Path> before) throws Exception {
    var after = leftovers();
    after.removeAll(before);
    for (int i = 0; i < 100 && after.stream().anyMatch(Files::exists); i++) Thread.sleep(200);
    assertTrue(after.stream().noneMatch(Files::exists), "temporary report files were left behind");
  }

  @Test
  void thePdfWorkerLeavesNoFilesAfterSuccessFailureTimeoutOrInterruption() throws Exception {
    var before = leftovers();
    assertTrue(new PdfService(45).convert("<html><body>Fine</body></html>").length > 100);
    assertEquals(
        "PDF_FAILED",
        assertThrows(Problem.class, () -> new PdfService(45).convert("<html><body>")).code);
    assertEquals(
        "PDF_TIMEOUT",
        assertThrows(Problem.class, () -> new PdfService(0).convert("<html/>")).code);
    Thread.currentThread().interrupt();
    try {
      assertEquals(
          "INTERRUPTED",
          assertThrows(Problem.class, () -> new PdfService(45).convert("<html/>")).code);
      assertTrue(Thread.currentThread().isInterrupted(), "the interruption is passed on");
    } finally {
      Thread.interrupted();
    }
    nothingStays(before);
  }

  @Test
  void theCacheKeepsAtMostFortyEightReports() {
    var store = new ReportStore(1_000_000, 60);
    var first = store.save(new byte[1], new byte[1]);
    ReportStore.Ready last = null;
    for (int i = 0; i < ReportStore.MAX_REPORTS; i++) last = store.save(new byte[1], new byte[1]);
    assertEquals(410, assertThrows(Problem.class, () -> store.get(first.id())).status);
    assertEquals(2, store.get(last.id()).bytes());
  }

  @Test
  void errorTextHoldsNoStackOrFileContent() throws Exception {
    var body =
        api.perform(
                multipart("/api/inspect")
                    .file(part("model", "x.json", "{\"secret-sentinel\": tru".getBytes(StandardCharsets.UTF_8))))
            .andExpect(status().isUnprocessableEntity())
            .andReturn().getResponse().getContentAsString();
    assertFalse(body.contains("sentinel") || body.contains("Exception"));
  }
}
