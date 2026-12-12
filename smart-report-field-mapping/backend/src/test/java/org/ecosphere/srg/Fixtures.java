package org.ecosphere.srg;

import com.fasterxml.jackson.databind.node.*;

import java.io.*;
import java.nio.charset.StandardCharsets;

final class Fixtures {
    static final Inputs INPUTS = new Inputs(80);

    static byte[] bytes(String file) {
        try (var in = Fixtures.class.getResourceAsStream("/static/examples/" + file)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String text(String file) {
        return new String(bytes(file), StandardCharsets.UTF_8);
    }

    static ObjectNode vpp() {
        return (ObjectNode) INPUTS.json(bytes("vpp.json"));
    }
}
