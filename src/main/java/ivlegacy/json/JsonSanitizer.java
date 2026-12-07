package ivlegacy.json;

import com.google.gson.JsonParser;
import ivlegacy.IVLegacy;
import ivlegacy.LegacyConfig;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class JsonSanitizer {
    private static final int MAX_SIZE = 16 * 1024 * 1024;

    private JsonSanitizer() {
    }

    public static InputStream sanitize(InputStream stream) {
        if (stream == null || !LegacyConfig.get().repairJson) {
            return stream;
        }
        try {
            byte[] raw = stream.readAllBytes();
            if (raw.length == 0 || raw.length > MAX_SIZE) {
                return new ByteArrayInputStream(raw);
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            String repaired = repair(text);
            if (repaired == null || repaired.equals(text)) {
                return new ByteArrayInputStream(raw);
            }
            return new ByteArrayInputStream(repaired.getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            IVLegacy.LOGGER.debug("Could not read JSON stream", exception);
            return stream;
        }
    }

    static String repair(String input) {
        String text = input;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.indexOf('{') < 0 && text.indexOf('[') < 0) {
            return null;
        }
        if (valid(text)) {
            return null;
        }
        String cleaned = stripTrailingCommas(stripComments(text));
        String balanced = balance(cleaned);
        if (valid(balanced)) {
            return balanced;
        }
        String normalized = normalize(balanced);
        if (normalized != null && valid(normalized)) {
            IVLegacy.LOGGER.debug("Normalized malformed legacy JSON ({} -> {} bytes)", input.length(), normalized.length());
            return normalized;
        }
        IVLegacy.LOGGER.debug("Could not repair legacy JSON");
        return null;
    }

    private static boolean valid(String input) {
        try {
            JsonParser.parseString(input);
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private static String stripComments(String input) {
        StringBuilder output = new StringBuilder(input.length());
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < input.length(); index++) {
            char current = input.charAt(index);
            if (inString) {
                output.append(current);
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
                output.append(current);
                continue;
            }
            if (current == '/' && index + 1 < input.length()) {
                char next = input.charAt(index + 1);
                if (next == '/') {
                    while (index < input.length() && input.charAt(index) != '\n') {
                        index++;
                    }
                    if (index < input.length()) {
                        output.append('\n');
                    }
                    continue;
                }
                if (next == '*') {
                    index += 2;
                    while (index + 1 < input.length() && !(input.charAt(index) == '*' && input.charAt(index + 1) == '/')) {
                        index++;
                    }
                    index++;
                    continue;
                }
            }
            output.append(current);
        }
        return output.toString();
    }

    private static String stripTrailingCommas(String input) {
        StringBuilder output = new StringBuilder(input.length());
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < input.length(); index++) {
            char current = input.charAt(index);
            if (inString) {
                output.append(current);
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
                output.append(current);
                continue;
            }
            if (current == ',') {
                int lookahead = index + 1;
                while (lookahead < input.length() && Character.isWhitespace(input.charAt(lookahead))) {
                    lookahead++;
                }
                if (lookahead < input.length() && (input.charAt(lookahead) == '}' || input.charAt(lookahead) == ']')) {
                    continue;
                }
            }
            output.append(current);
        }
        return output.toString();
    }

    private static String balance(String input) {
        StringBuilder output = new StringBuilder(input.length() + 16);
        List<Character> stack = new ArrayList<>();
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < input.length(); index++) {
            char current = input.charAt(index);
            if (inString) {
                output.append(current);
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
                output.append(current);
                continue;
            }
            if (current == '{' || current == '[') {
                stack.add(current);
                output.append(current);
                continue;
            }
            if (current == '}' || current == ']') {
                if (stack.isEmpty()) {
                    output.append(current);
                    continue;
                }
                char top = stack.get(stack.size() - 1);
                char expected = top == '{' ? '}' : ']';
                if (current == expected) {
                    stack.remove(stack.size() - 1);
                    output.append(current);
                    continue;
                }
                char matchingOpen = current == '}' ? '{' : '[';
                int matchingIndex = stack.lastIndexOf(matchingOpen);
                if (matchingIndex > 0) {
                    while (stack.size() - 1 > matchingIndex) {
                        char open = stack.remove(stack.size() - 1);
                        output.append(open == '{' ? '}' : ']');
                    }
                    stack.remove(stack.size() - 1);
                    output.append(current);
                } else {
                    stack.remove(stack.size() - 1);
                    output.append(expected);
                }
                continue;
            }
            output.append(current);
        }
        if (inString) {
            output.append('"');
        }
        while (!stack.isEmpty()) {
            int last = output.length() - 1;
            while (last >= 0 && Character.isWhitespace(output.charAt(last))) {
                last--;
            }
            if (last >= 0 && output.charAt(last) == ',') {
                output.deleteCharAt(last);
            }
            char open = stack.remove(stack.size() - 1);
            output.append(open == '{' ? '}' : ']');
        }
        return output.toString();
    }

    private static String normalize(String input) {
        List<Token> tokens = tokenize(input);
        if (tokens == null || tokens.isEmpty()) {
            return null;
        }
        Parser parser = new Parser(tokens);
        if (!parser.parseValue()) {
            return null;
        }
        return parser.output.toString();
    }

    private static List<Token> tokenize(String input) {
        List<Token> tokens = new ArrayList<>();
        int index = 0;
        while (index < input.length()) {
            char current = input.charAt(index);
            if (Character.isWhitespace(current)) {
                index++;
                continue;
            }
            if (current == '{' || current == '}' || current == '[' || current == ']' || current == ':' || current == ',') {
                tokens.add(new Token(String.valueOf(current), current));
                index++;
                continue;
            }
            if (current == '"') {
                int start = index;
                index++;
                boolean escaped = false;
                while (index < input.length()) {
                    char character = input.charAt(index);
                    index++;
                    if (escaped) {
                        escaped = false;
                    } else if (character == '\\') {
                        escaped = true;
                    } else if (character == '"') {
                        break;
                    }
                }
                String raw = input.substring(start, index);
                if (!raw.endsWith("\"") || raw.length() == 1) {
                    raw = raw + "\"";
                }
                tokens.add(new Token(raw, 's'));
                continue;
            }
            int start = index;
            while (index < input.length()) {
                char character = input.charAt(index);
                if (Character.isWhitespace(character) || character == '{' || character == '}' || character == '['
                        || character == ']' || character == ':' || character == ',' || character == '"') {
                    break;
                }
                index++;
            }
            if (index == start) {
                return null;
            }
            tokens.add(new Token(input.substring(start, index), 'v'));
        }
        return tokens;
    }

    private record Token(String text, char kind) {
    }

    private static final class Parser {
        private final List<Token> tokens;
        private final StringBuilder output = new StringBuilder();
        private int position;

        private Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        private boolean parseValue() {
            Token token = peek();
            if (token == null) {
                return false;
            }
            if (token.kind == '{') {
                return parseObject();
            }
            if (token.kind == '[') {
                return parseArray();
            }
            if (token.kind == 's' || token.kind == 'v') {
                output.append(token.text);
                position++;
                return true;
            }
            return false;
        }

        private boolean parseObject() {
            position++;
            output.append('{');
            boolean first = true;
            while (true) {
                Token token = peek();
                if (token == null) {
                    break;
                }
                if (token.kind == '}') {
                    position++;
                    break;
                }
                if (token.kind == ',' || token.kind == ':') {
                    position++;
                    continue;
                }
                if (token.kind == ']') {
                    break;
                }
                if (!first) {
                    output.append(',');
                }
                if (token.kind == 's') {
                    output.append(token.text);
                    position++;
                } else {
                    output.append("\"field\"");
                    position++;
                }
                Token colon = peek();
                if (colon != null && colon.kind == ':') {
                    position++;
                }
                output.append(':');
                if (!parseValue()) {
                    output.append("null");
                }
                first = false;
            }
            output.append('}');
            return true;
        }

        private boolean parseArray() {
            position++;
            output.append('[');
            boolean first = true;
            while (true) {
                Token token = peek();
                if (token == null) {
                    break;
                }
                if (token.kind == ']') {
                    position++;
                    break;
                }
                if (token.kind == ',' || token.kind == ':') {
                    position++;
                    continue;
                }
                if (token.kind == '}') {
                    break;
                }
                if (!first) {
                    output.append(',');
                }
                if (!parseValue()) {
                    position++;
                    continue;
                }
                first = false;
            }
            output.append(']');
            return true;
        }

        private Token peek() {
            return position < tokens.size() ? tokens.get(position) : null;
        }
    }
}
