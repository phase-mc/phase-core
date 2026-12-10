package dev.phasecore.config;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * The share code of a config: {@code PHASE1:} and base64url without padding of the zlib-compressed UTF-8 JSON of the
 * config, without its times. A code longer than 16 KB or more than 256 KB of JSON is refused; the JSON is inflated with
 * that cap, so a small code can never unpack into a flood. Free of game classes.
 */
public final class ShareCode {
    public static final String PREFIX = "PHASE1:";
    public static final int MAX_CODE = 16 * 1024;
    public static final int MAX_JSON = 256 * 1024;

    /** Why a code was refused; each has its own honest message in the Pult. */
    public enum Problem {
        EMPTY, NOT_A_CODE, TOO_LONG, BROKEN, TOO_BIG, NOT_A_CONFIG;

        public String messageKey() {
            return "phase-core.configs.error." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final class Invalid extends Exception {
        public final Problem problem;

        public Invalid(Problem problem) {
            super(problem.name());
            this.problem = problem;
        }
    }

    private ShareCode() {
    }

    /** The code of a config; {@link Problem#TOO_BIG} when it would not fit into 16 KB. */
    public static String encode(NamedConfig config) throws Invalid {
        byte[] json = config.toCodeJson().getBytes(StandardCharsets.UTF_8);
        if (json.length > MAX_JSON) {
            throw new Invalid(Problem.TOO_BIG);
        }
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(json);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!deflater.finished()) {
                out.write(buf, 0, deflater.deflate(buf));
            }
            String code = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
            if (code.length() > MAX_CODE) {
                throw new Invalid(Problem.TOO_BIG);
            }
            return code;
        } finally {
            deflater.end();
        }
    }

    /** Reads a code (spaces and line breaks around and inside it are forgiven); never trusts its sizes. */
    public static NamedConfig decode(String raw) throws Invalid {
        if (raw == null || raw.isBlank()) {
            throw new Invalid(Problem.EMPTY);
        }
        // whitespace from chats and line wrapping is not part of the code; a clipboard far beyond the limit is no code
        if (raw.length() > MAX_CODE * 4) {
            throw new Invalid(Problem.TOO_LONG);
        }
        StringBuilder b = new StringBuilder(Math.min(raw.length(), MAX_CODE + 1));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!Character.isWhitespace(c)) {
                b.append(c);
            }
        }
        String code = b.toString();
        if (!code.startsWith(PREFIX)) {
            throw new Invalid(Problem.NOT_A_CODE);
        }
        if (code.length() > MAX_CODE) {
            throw new Invalid(Problem.TOO_LONG);
        }
        String body = code.substring(PREFIX.length());
        if (body.isEmpty()) {
            throw new Invalid(Problem.BROKEN);
        }
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_')) {
                throw new Invalid(Problem.BROKEN);
            }
        }
        byte[] packed;
        try {
            packed = Base64.getUrlDecoder().decode(body);
        } catch (IllegalArgumentException e) {
            throw new Invalid(Problem.BROKEN);
        }
        String json = utf8(inflate(packed));
        NamedConfig config = NamedConfig.parse(json);
        if (config == null || config.name.isEmpty()) {
            throw new Invalid(Problem.NOT_A_CONFIG);
        }
        config.createdAt = 0L;
        config.updatedAt = 0L;
        return config;
    }

    /** Inflates a zlib stream, stopping as soon as the output would pass {@link #MAX_JSON}. */
    static byte[] inflate(byte[] packed) throws Invalid {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(packed);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0) {
                    if (inflater.finished()) {
                        break;
                    }
                    // the stream wants more input or a dictionary: it was cut short or is no zlib stream
                    throw new Invalid(Problem.BROKEN);
                }
                if (out.size() + n > MAX_JSON) {
                    throw new Invalid(Problem.TOO_BIG);
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new Invalid(Problem.BROKEN);
        } finally {
            inflater.end();
        }
    }

    private static String utf8(byte[] bytes) throws Invalid {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new Invalid(Problem.BROKEN);
        }
    }
}
