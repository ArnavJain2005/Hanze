package org.ecosphere.srg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.system.ApplicationHome;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Component
final class PdfService {
    /** The most memory the separate PDF process may use. */
    private static final String WORKER_HEAP = "-Xmx192m";

    private final int seconds;

    PdfService(@Value("${srg.pdf-timeout-seconds:45}") int seconds) {
        this.seconds = seconds;
    }

    byte[] convert(String html) {
        Path dir = null;
        Process child = null;
        try {
            dir = Files.createTempDirectory("srg-report-");
            Path input = dir.resolve("preview.xhtml"), output = dir.resolve("report.pdf");
            Files.writeString(input, html);
            String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
            var java =
                    Path.of(
                                    System.getProperty("java.home"),
                                    "bin",
                                    os.startsWith("windows") ? "java.exe" : "java")
                            .toString();
            var cmd = new ArrayList<>(List.of(java, WORKER_HEAP, "-Djava.awt.headless=true"));
            var source = new ApplicationHome(Application.class).getSource();
            if (source != null && source.isFile() && source.getName().endsWith(".jar")) {
                cmd.addAll(
                        List.of(
                                "-Dloader.main=" + PdfWorker.class.getName(),
                                "-cp",
                                source.getAbsolutePath(),
                                "org.springframework.boot.loader.launch.PropertiesLauncher"));
            } else {
                cmd.addAll(
                        List.of(
                                "-cp",
                                System.getProperty(
                                        "surefire.test.class.path",
                                        System.getProperty("java.class.path")),
                                PdfWorker.class.getName()));
            }
            cmd.add(input.toString());
            cmd.add(output.toString());
            child =
                    new ProcessBuilder(cmd)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .start();
            if (!child.waitFor(seconds, TimeUnit.SECONDS))
                throw new Problem(
                        503,
                        "PDF_TIMEOUT",
                        "PDF rendering timed out. Reduce the report size and generate again.");
            if (child.exitValue() != 0 || !Files.isRegularFile(output) || Files.size(output) < 100)
                throw new Problem(
                        503,
                        "PDF_FAILED",
                        "The PDF renderer could not finish. Reduce the report size or check the"
                            + " Java installation.");
            return Files.readAllBytes(output);
        } catch (IOException e) {
            throw new Problem(
                    503,
                    "PDF_UNAVAILABLE",
                    "Java could not create a temporary PDF. Check temporary-folder access.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Problem(503, "INTERRUPTED", "Report generation was interrupted.");
        } finally {
            if (child != null && child.isAlive()) {
                child.destroyForcibly();
                child.onExit().join();
            }
            if (dir != null) {
                try {
                    Files.deleteIfExists(dir.resolve("preview.xhtml"));
                    Files.deleteIfExists(dir.resolve("report.pdf"));
                    Files.deleteIfExists(dir);
                } catch (IOException e) {
                    dir.toFile().deleteOnExit();
                    dir.resolve("preview.xhtml").toFile().deleteOnExit();
                    dir.resolve("report.pdf").toFile().deleteOnExit();
                }
            }
        }
    }
}
