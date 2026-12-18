package megalodonte.application.messaging;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/**
 * One bounded UTF-8 JSON envelope per line; stdout must contain protocol only.
 * <p>
 * Each side numbers what it sends from 1 and checks that what it receives arrives in
 * sequence, so a lost, duplicated or injected line is detected. The size limit
 * protects the reader from unbounded buffering: it counts UTF-16 characters of the
 * JSON line, not encoded bytes.
 */
final class NativeWire {
    /** Protocol version written in, and required from, every envelope. */
    static final int VERSION = 1;
    /** Maximum length of one JSON line: 1024 * 1024 = 1,048,576 characters (1 Mi). */
    static final int MAX_FRAME = 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    /**
     * Envelope of every protocol message.
     *
     * @param version    protocol version, must equal {@link #VERSION}
     * @param generation worker generation the message belongs to, at least 1; lets both
     *                   sides reject messages of a replaced worker
     * @param sequence   per-direction counter starting at 1
     * @param type       message type, e.g. {@code HELLO}, {@code SNAPSHOT}, {@code EVENT}
     * @param payload    message body, decoded on demand with {@link #body(Class)}
     */
    record Message(int version, long generation, long sequence, String type, JsonElement payload) {
        /**
         * Decodes the payload.
         *
         * @param type class of the expected body
         * @param <T>  body type
         * @return the decoded body
         * @throws com.google.gson.JsonSyntaxException if the payload does not match {@code type}
         */
        <T> T body(Class<T> type) { return JSON.fromJson(payload, type); }
    }
    private final Reader input;
    private final Writer output;
    private long sent;
    private long received;
    /**
     * Wraps the two streams with UTF-8 buffered readers and writers. The streams are not
     * closed by this class.
     *
     * @param input  stream to read envelopes from
     * @param output stream to write envelopes to
     */
    NativeWire(InputStream input, OutputStream output) {
        this.input = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        this.output = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
    }
    /**
     * Serializes and writes one envelope followed by a newline, then flushes. Synchronized
     * because several threads may send on the same wire; the sequence number is taken
     * inside the lock so numbering matches the write order.
     *
     * @param generation generation to stamp on the envelope
     * @param type       message type
     * @param body       payload object, converted with Gson
     * @throws IOException if the encoded line exceeds {@link #MAX_FRAME} (the sequence
     *         number is consumed anyway) or writing fails
     */
    synchronized void send(long generation, String type, Object body) throws IOException {
        String frame = JSON.toJson(new Message(VERSION, generation, ++sent, type, JSON.toJsonTree(body)));
        if (frame.length() > MAX_FRAME) throw new IOException("Native message exceeds size limit");
        output.write(frame); output.write('\n'); output.flush();
    }
    /**
     * Blocks until a full line is available and returns it as a validated envelope. Not
     * thread-safe; each wire has a single reader.
     *
     * @return the next message, or {@code null} when the stream ended cleanly at a line
     *         boundary
     * @throws IOException if the JSON is invalid, the version, generation, sequence, type
     *         or payload is wrong, or the line exceeds {@link #MAX_FRAME}
     * @throws EOFException if the stream ends in the middle of a line
     */
    Message read() throws IOException {
        var line = new StringBuilder();
        for (int character; (character = input.read()) != -1;) {
            if (character == '\n') {
                try {
                    Message message = JSON.fromJson(line.toString(), Message.class);
                    if (message == null || message.version != VERSION || message.generation < 1
                            || message.sequence != received + 1 || message.type == null || message.payload == null)
                        throw new IOException("Invalid native protocol version, sequence or envelope");
                    received = message.sequence;
                    return message;
                } catch (JsonParseException | IllegalStateException error) {
                    throw new IOException("Invalid native JSON message", error);
                }
            }
            if (line.length() >= MAX_FRAME) throw new IOException("Native message exceeds size limit");
            line.append((char) character);
        }
        if (!line.isEmpty()) throw new EOFException("Truncated native message");
        return null;
    }
}
