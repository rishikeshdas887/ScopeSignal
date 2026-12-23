package com.scopesignal.web;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rejects API bodies larger than 64 KB. A declared Content-Length is checked
 * before the body is read. Bodies without a Content-Length (chunked) are
 * counted while they are read and stopped at the same limit.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestSizeFilter extends OncePerRequestFilter {

    static final long MAX_BODY_BYTES = 64 * 1024;
    static final String TOO_LARGE_BODY =
            "{\"error\":{\"code\":\"PAYLOAD_TOO_LARGE\",\"message\":\"The request body is too large. The limit is 64 KB.\",\"fields\":{}}}";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path != null && path.startsWith("/api/")) {
            long declared = request.getContentLengthLong();
            if (declared > MAX_BODY_BYTES) {
                writeTooLarge(response);
                return;
            }
            if (declared < 0) {
                chain.doFilter(new LimitedBodyRequest(request), response);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    static void writeTooLarge(HttpServletResponse response) throws IOException {
        response.setStatus(413);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(TOO_LARGE_BODY);
    }

    /** Thrown while reading a body that grows past the limit without a Content-Length. */
    public static class PayloadTooLargeException extends IOException {
        public PayloadTooLargeException() {
            super("Request body is too large.");
        }
    }

    /** Wraps a request without a Content-Length so its body stream stops at the limit. */
    private static final class LimitedBodyRequest extends HttpServletRequestWrapper {

        LimitedBodyRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            return new LimitedServletInputStream(super.getInputStream());
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null || encoding.isBlank()
                    ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public long getContentLengthLong() {
            return -1;
        }
    }

    private static final class LimitedServletInputStream extends ServletInputStream {

        private final InputStream delegate;
        private long count;

        LimitedServletInputStream(InputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) {
                add(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = delegate.read(buffer, offset, length);
            if (read > 0) {
                add(read);
            }
            return read;
        }

        private void add(int bytes) throws PayloadTooLargeException {
            count += bytes;
            if (count > MAX_BODY_BYTES) {
                throw new PayloadTooLargeException();
            }
        }

        @Override
        public boolean isFinished() {
            return false;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            // The API reads request bodies synchronously.
        }
    }
}
