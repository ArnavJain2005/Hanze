package org.ecosphere.srg;

final class Problem extends RuntimeException {
    final int status;
    final String code;

    Problem(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static Problem input(String message) {
        return new Problem(422, "INVALID_INPUT", message);
    }

    static void require(boolean ok, String message) {
        if (!ok) throw input(message);
    }
}
