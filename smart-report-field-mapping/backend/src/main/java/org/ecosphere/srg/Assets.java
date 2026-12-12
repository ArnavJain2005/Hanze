package org.ecosphere.srg;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

final class Assets {
    private Assets() {}

    static String logo(String original) {
        if (!original.startsWith("data:image/svg+xml;base64,")) return "";
        try {
            var hash =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(original.getBytes(StandardCharsets.UTF_8)));
            try (var in = Assets.class.getResourceAsStream("/logos/" + hash + ".png")) {
                return in == null
                        ? ""
                        : "data:image/png;base64,"
                                + Base64.getEncoder().encodeToString(in.readAllBytes());
            }
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Bundled logo unavailable.", e);
        }
    }
}
