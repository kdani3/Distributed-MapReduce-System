package gr.tuc.distributed.cli.util;

import java.io.ByteArrayOutputStream; // we assemble the entire multipart body in memory as a byte array
import java.io.IOException;
import java.net.http.HttpRequest;      // HttpRequest.BodyPublisher is the interface we need to implement
import java.nio.ByteBuffer;           // the HTTP client sends data as ByteBuffers through the Flow API
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;           // to read the entire file into a byte array
import java.nio.file.Path;
import java.util.concurrent.Flow;     // Java's reactive streams interface — required by BodyPublisher

/**
 * A simple multipart/form-data body publisher for Java's built-in HttpClient.
 *
 * Java's HttpClient doesn't have built-in multipart support, so we have to
 * build the request body ourselves. Multipart is the format browsers use for
 * file uploads — the body is split into parts separated by a boundary string,
 * where each part has its own headers (like Content-Disposition with the
 * field name and filename).
 *
 * We read the whole file into memory as a byte array before sending, which
 * works fine for typical data files and JARs.
 */
public class MultipartBodyPublisher implements HttpRequest.BodyPublisher {

    // the fully assembled multipart body — built once in the constructor
    private final byte[] body;

    public MultipartBodyPublisher(String boundary, String fieldName, Path file) throws IOException {
        var out = new ByteArrayOutputStream();

        // write the part header — the boundary line + Content-Disposition tells the server
        // the field name ("file") and the original filename
        String header = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + fieldName
                + "\"; filename=\"" + file.getFileName() + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n"; // blank line separates headers from body
        out.write(header.getBytes(StandardCharsets.UTF_8));

        // write the actual file content
        out.write(Files.readAllBytes(file));

        // the closing boundary has "--" appended to signal it's the last part
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        body = out.toByteArray();
    }

    // tells the HTTP client the exact size of the body upfront (no chunked transfer needed)
    @Override
    public long contentLength() { return body.length; }

    // we delegate to the built-in byte array publisher instead of implementing
    // the Flow subscriber protocol ourselves — no need to reinvent that
    @Override
    public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
        HttpRequest.BodyPublishers.ofByteArray(body).subscribe(subscriber);
    }
}
