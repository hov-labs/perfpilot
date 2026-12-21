package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tiny strict JSON reader/writer in pure Java (no {@code org.json}, which is not usable in JVM
 * unit tests). Values map to {@link Map} (insertion-ordered), {@link List}, {@link String},
 * {@link Double}, {@link Boolean} and {@code null}. Nesting is limited to {@link #MAX_DEPTH}.
 */
public final class MiniJson {

    /** Maximum nesting of arrays/objects (guards against stack overflow on hostile input). */
    public static final int MAX_DEPTH = 64;

    /** Thrown for any malformed input. */
    public static final class JsonException extends Exception {
        public JsonException(@NonNull String message) {
            super(message);
        }
    }

    private final String s;
    private int pos;

    private MiniJson(@NonNull String s) {
        this.s = s;
    }

    /** Parses one JSON value; trailing non-whitespace is an error. */
    @Nullable
    public static Object parse(@NonNull String text) throws JsonException {
        MiniJson p = new MiniJson(text);
        p.skipWs();
        Object v = p.value(0);
        p.skipWs();
        if (p.pos != p.s.length()) {
            throw p.error("trailing characters");
        }
        return v;
    }

    /** JSON string literal of {@code value} (quotes included, control characters escaped). */
    @NonNull
    public static String quote(@Nullable String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        quote(value, sb);
        return sb.toString();
    }

    /** Appends the JSON string literal of {@code value} to {@code sb}. */
    public static void quote(@NonNull String value, @NonNull StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------ typed access helpers

    /** {@code obj[key]} if {@code obj} is an object, else {@code null}. */
    @Nullable
    public static Object get(@Nullable Object obj, @NonNull String key) {
        return obj instanceof Map ? ((Map<?, ?>) obj).get(key) : null;
    }

    /** {@code list[index]} if {@code list} is an array with that index, else {@code null}. */
    @Nullable
    public static Object at(@Nullable Object list, int index) {
        if (list instanceof List && index >= 0 && index < ((List<?>) list).size()) {
            return ((List<?>) list).get(index);
        }
        return null;
    }

    @Nullable
    public static String string(@Nullable Object value) {
        return value instanceof String ? (String) value : null;
    }

    /** Number value (also accepts numeric strings); {@code fallback} otherwise. */
    public static double number(@Nullable Object value, double fallback) {
        if (value instanceof Double) {
            double d = (Double) value;
            return Double.isNaN(d) || Double.isInfinite(d) ? fallback : d;
        }
        if (value instanceof String) {
            try {
                double d = Double.parseDouble(((String) value).trim());
                return Double.isNaN(d) || Double.isInfinite(d) ? fallback : d;
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    @NonNull
    public static List<?> list(@Nullable Object value) {
        return value instanceof List ? (List<?>) value : new ArrayList<>();
    }

    // ------------------------------------------------------------------ parser

    @Nullable
    private Object value(int depth) throws JsonException {
        if (depth > MAX_DEPTH) {
            throw error("nesting too deep");
        }
        if (pos >= s.length()) {
            throw error("unexpected end");
        }
        char c = s.charAt(pos);
        switch (c) {
            case '{':
                return object(depth);
            case '[':
                return array(depth);
            case '"':
                return string();
            case 't':
                literal("true");
                return Boolean.TRUE;
            case 'f':
                literal("false");
                return Boolean.FALSE;
            case 'n':
                literal("null");
                return null;
            default:
                if (c == '-' || (c >= '0' && c <= '9')) {
                    return number();
                }
                throw error("unexpected '" + c + "'");
        }
    }

    @NonNull
    private Map<String, Object> object(int depth) throws JsonException {
        Map<String, Object> map = new LinkedHashMap<>();
        pos++; // {
        skipWs();
        if (peek() == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWs();
            if (peek() != '"') {
                throw error("expected a key");
            }
            String key = string();
            skipWs();
            expect(':');
            skipWs();
            map.put(key, value(depth + 1));
            skipWs();
            char c = next();
            if (c == '}') {
                return map;
            }
            if (c != ',') {
                throw error("expected ',' or '}'");
            }
        }
    }

    @NonNull
    private List<Object> array(int depth) throws JsonException {
        List<Object> list = new ArrayList<>();
        pos++; // [
        skipWs();
        if (peek() == ']') {
            pos++;
            return list;
        }
        while (true) {
            skipWs();
            list.add(value(depth + 1));
            skipWs();
            char c = next();
            if (c == ']') {
                return list;
            }
            if (c != ',') {
                throw error("expected ',' or ']'");
            }
        }
    }

    @NonNull
    private String string() throws JsonException {
        pos++; // opening quote
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= s.length()) {
                throw error("unterminated string");
            }
            char c = s.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw error("control character in string");
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            char e = next();
            switch (e) {
                case '"':
                case '\\':
                case '/':
                    sb.append(e);
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'u':
                    if (pos + 4 > s.length()) {
                        throw error("bad \\u escape");
                    }
                    try {
                        sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw error("bad \\u escape");
                    }
                    pos += 4;
                    break;
                default:
                    throw error("bad escape \\" + e);
            }
        }
    }

    @NonNull
    private Double number() throws JsonException {
        int start = pos;
        if (peek() == '-') {
            pos++;
        }
        if (peek() == '0') {
            pos++;
        } else if (isDigit(peek())) {
            while (isDigit(peek())) {
                pos++;
            }
        } else {
            throw error("bad number");
        }
        if (peek() == '.') {
            pos++;
            if (!isDigit(peek())) {
                throw error("bad number");
            }
            while (isDigit(peek())) {
                pos++;
            }
        }
        if (peek() == 'e' || peek() == 'E') {
            pos++;
            if (peek() == '+' || peek() == '-') {
                pos++;
            }
            if (!isDigit(peek())) {
                throw error("bad number");
            }
            while (isDigit(peek())) {
                pos++;
            }
        }
        return Double.parseDouble(s.substring(start, pos));
    }

    private void literal(@NonNull String word) throws JsonException {
        if (!s.startsWith(word, pos)) {
            throw error("expected " + word);
        }
        pos += word.length();
    }

    private void expect(char c) throws JsonException {
        if (next() != c) {
            throw error("expected '" + c + "'");
        }
    }

    private char next() throws JsonException {
        if (pos >= s.length()) {
            throw error("unexpected end");
        }
        return s.charAt(pos++);
    }

    private char peek() {
        return pos < s.length() ? s.charAt(pos) : '\0';
    }

    private void skipWs() {
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    @NonNull
    private JsonException error(@NonNull String what) {
        return new JsonException("JSON: " + what + " at " + pos);
    }
}
