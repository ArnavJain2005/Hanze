package org.ecosphere.srg;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.*;

import java.io.IOException;

@RestControllerAdvice
final class Errors {
    record ErrorBody(String code, String message) {}

    @ExceptionHandler(Problem.class)
    ResponseEntity<ErrorBody> problem(Problem p) {
        return ResponseEntity.status(p.status).body(new ErrorBody(p.code, p.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorBody> limit() {
        return problem(
                new Problem(413, "UPLOAD_LIMIT", "Upload is too large. Choose a smaller file."));
    }

    @ExceptionHandler({
        MultipartException.class,
        ServletRequestBindingException.class,
        MethodArgumentTypeMismatchException.class
    })
    ResponseEntity<ErrorBody> request() {
        return problem(
                new Problem(400, "BAD_REQUEST", "Check the required form fields and report ID."));
    }

    @ExceptionHandler({IOException.class, IllegalStateException.class})
    ResponseEntity<ErrorBody> internal() {
        return problem(
                new Problem(500, "REPORT_ERROR", "The server could not complete this report."));
    }
}

@Component
final class PrivateResponses extends OncePerRequestFilter {
    protected void doFilterInternal(
            HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (req.getRequestURI().startsWith("/api/")) {
            res.setHeader("Cache-Control", "no-store");
            res.setHeader("Referrer-Policy", "no-referrer");
            res.setHeader("X-Content-Type-Options", "nosniff");
        }
        chain.doFilter(req, res);
    }
}
