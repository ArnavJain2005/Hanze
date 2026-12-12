package org.ecosphere.srg;

import com.openhtmltopdf.outputdevice.helper.*;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.util.XRLog;

import java.io.*;
import java.nio.file.*;

/** Separate JVM; the parent can terminate a stuck layout and discard an incomplete file. */
public final class PdfWorker {
    public static void main(String[] args) {
        try {
            XRLog.setLoggingEnabled(false);
            var renderer = new PdfRendererBuilder();
            for (var priority : ExternalResourceControlPriority.values())
                renderer.useExternalResourceAccessControl(
                        (url, type) -> url != null && url.startsWith("data:image/png;base64,"),
                        priority);
            renderer.useFont(
                    () -> PdfWorker.class.getResourceAsStream("/fonts/DejaVuSans.ttf"),
                    "ReportSans",
                    400,
                    FontStyle.NORMAL,
                    true);
            renderer.useFont(
                    () -> PdfWorker.class.getResourceAsStream("/fonts/DejaVuSans-Bold.ttf"),
                    "ReportSans",
                    700,
                    FontStyle.NORMAL,
                    true);
            renderer.withHtmlContent(Files.readString(Path.of(args[0])), null);
            renderer.withProducer("Smart Report Generator");
            try (var stream = Files.newOutputStream(Path.of(args[1]));
                    var out =
                            new BufferedOutputStream(
                                    new FilterOutputStream(stream) {
                                        long total = 0;

                                        private void count(int n) throws IOException {
                                            total += n;
                                            if (total > 8_388_608)
                                                throw new IOException("PDF limit");
                                        }

                                        public void write(int b) throws IOException {
                                            count(1);
                                            out.write(b);
                                        }

                                        public void write(byte[] b, int off, int len)
                                                throws IOException {
                                            count(len);
                                            out.write(b, off, len);
                                        }
                                    })) {
                renderer.toStream(out);
                renderer.run();
            }
        } catch (Exception e) {
            System.exit(2);
        }
    }
}
