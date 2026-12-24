/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The bundled language server in a process of its own, asked about texts.
 *
 * <p>It speaks just enough of the protocol for that. The process ends after four minutes in any case, so a server that
 * does not answer makes a test fail and not hang.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ServerProcess implements AutoCloseable {

    /**
     * Longest life of the process in minutes.
     */
    private static final int MINUTES = 4;

    /**
     * Header of a message that gives its length.
     */
    private static final Pattern LENGTH = Pattern.compile("Content-Length: (\\d+)");

    /**
     * Support that turns the server's words into colours, as it does in the editor.
     */
    private final XiniSemanticTokensSupport support = new XiniSemanticTokensSupport();

    /**
     * The process.
     */
    private final Process process;

    /**
     * What the server writes.
     */
    private final InputStream input;

    /**
     * What the server reads.
     */
    private final OutputStream output;

    /**
     * Token types in the order of the server's legend.
     */
    private final List<String> types;

    /**
     * Token modifiers in the order of the server's legend.
     */
    private final List<String> modifiers;

    /**
     * Number of the last request.
     */
    private int requests;

    /**
     * Starts the server and greets it as the IDE does.
     *
     * @throws IOException if the process does not start or answer
     */
    ServerProcess() throws IOException {
        this.process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx1g", "-jar", jar().toString(), "--stdio")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        CompletableFuture.delayedExecutor(MINUTES, TimeUnit.MINUTES).execute(this.process::destroyForcibly);
        this.input = new BufferedInputStream(this.process.getInputStream());
        this.output = this.process.getOutputStream();
        final String answer = this.ask("initialize", "{\"processId\":null,\"rootUri\":null,\"capabilities\":"
                + "{\"textDocument\":{\"semanticTokens\":{\"requests\":{\"full\":true},\"formats\":[\"relative\"],"
                + "\"tokenTypes\":" + array(this.support.getTokenTypes()) + ",\"tokenModifiers\":"
                + array(this.support.getTokenModifiers()) + "}}}}");
        this.types = strings(answer, "tokenTypes");
        this.modifiers = strings(answer, "tokenModifiers");
        this.send("{\"jsonrpc\":\"2.0\",\"method\":\"initialized\",\"params\":{}}");
    }

    /**
     * Returns the server jar that the build puts into the plugin.
     *
     * @return the jar
     */
    @NotNull
    static Path jar() {
        return Path.of(Objects.requireNonNull(System.getProperty("xini.server.jar"), "xini.server.jar"));
    }

    /**
     * Returns the colours of a text.
     *
     * @param name name of its file
     * @param text the text, with {@code \\n} as its only line end
     * @return a part of the text for each token, in their order
     * @throws IOException if the server does not answer
     */
    @NotNull
    @Unmodifiable List<Part> colours(@NotNull final String name, @NotNull final String text) throws IOException {
        return this.parts(this.ask("file:///xini-colours/" + (this.requests + 1) + "/" + name, text,
                "textDocument/semanticTokens/full"), text);
    }

    /**
     * Opens a text, asks one question about the whole of it and closes it.
     *
     * @param uri address of its file
     * @param text the text, with {@code \\n} as its only line end
     * @param method name of a request that takes nothing but the document
     * @return the answer as JSON
     * @throws IOException if the server does not answer
     */
    @NotNull
    String ask(@NotNull final String uri, @NotNull final String text, @NotNull final String method)
            throws IOException {
        return this.ask(uri, text, method, "");
    }

    /**
     * Opens a text, asks one question about a place in it and closes it.
     *
     * @param uri address of its file
     * @param text the text, with {@code \\n} as its only line end
     * @param method name of a request that takes the document and a position
     * @param line zero-based line
     * @param character number of UTF-16 units before the place in its line
     * @return the answer as JSON
     * @throws IOException if the server does not answer
     */
    @NotNull
    String ask(@NotNull final String uri, @NotNull final String text, @NotNull final String method, final int line,
               final int character) throws IOException {
        return this.ask(uri, text, method, ",\"position\":{\"line\":" + line + ",\"character\":" + character + "}");
    }

    /**
     * Opens a text, asks one question about it and closes it.
     *
     * @param uri address of its file
     * @param text the text
     * @param method name of the request
     * @param more further parameters as JSON, each behind a comma
     * @return the answer as JSON
     * @throws IOException if the server does not answer
     */
    @NotNull
    private String ask(@NotNull final String uri, @NotNull final String text, @NotNull final String method,
                       @NotNull final String more) throws IOException {
        final String document = "{\"uri\":\"" + uri + "\"";
        this.send("{\"jsonrpc\":\"2.0\",\"method\":\"textDocument/didOpen\",\"params\":{\"textDocument\":" + document
                + ",\"languageId\":\"xini\",\"version\":1,\"text\":" + quoted(text) + "}}}");
        final String answer = this.ask(method, "{\"textDocument\":" + document + "}" + more + "}");
        this.send("{\"jsonrpc\":\"2.0\",\"method\":\"textDocument/didClose\",\"params\":{\"textDocument\":" + document
                + "}}}");
        return answer;
    }

    /**
     * Reads the tokens of an answer.
     *
     * @param answer the answer
     * @param text text the tokens belong to
     * @return the parts of the text
     */
    @NotNull
    private @Unmodifiable List<Part> parts(@NotNull final String answer, @NotNull final String text) {
        final Matcher data = Pattern.compile("\"data\":\\[([\\d,\\s]*)]").matcher(answer);
        if (!data.find()) {
            throw new AssertionError("no tokens in " + answer);
        }
        if (data.group(1).isBlank()) {
            return List.of();
        }
        final int[] numbers = Pattern.compile(",").splitAsStream(data.group(1)).map(String::strip)
                .mapToInt(Integer::parseInt).toArray();
        final List<Part> parts = new ArrayList<>();
        int line = 0;
        int start = 0;
        for (int position = 0; position < numbers.length; position += 5) {
            if (numbers[position] > 0) {
                for (int skipped = 0; skipped < numbers[position]; skipped++) {
                    line = text.indexOf('\n', line) + 1;
                }
                start = line;
            }
            start += numbers[position + 1];
            final int mask = numbers[position + 4];
            final List<String> set = new ArrayList<>();
            for (int bit = 0; bit < this.modifiers.size(); bit++) {
                if ((mask & 1 << bit) != 0) {
                    set.add(this.modifiers.get(bit));
                }
            }
            parts.add(new Part(start, start + numbers[position + 2],
                    this.support.getTextAttributesKey(this.types.get(numbers[position + 3]), set)));
        }
        return List.copyOf(parts);
    }

    /**
     * Sends a request and waits for its answer.
     *
     * @param method name of the request
     * @param parameters its parameters as JSON
     * @return the answer
     * @throws IOException if the server ends without one
     */
    @NotNull
    private String ask(@NotNull final String method, @NotNull final String parameters) throws IOException {
        final int request = ++this.requests;
        this.send("{\"jsonrpc\":\"2.0\",\"id\":" + request + ",\"method\":\"" + method + "\",\"params\":" + parameters
                + "}");
        final Pattern id = Pattern.compile("\"id\":\\s*" + request + "\\b");
        while (true) {
            final String message = this.receive();
            // The colon tells the name of a request from the token type "method" in the legend.
            if (!message.contains("\"method\":") && id.matcher(message).find()) {
                return message;
            }
        }
    }

    /**
     * Sends one message.
     *
     * @param message the message as JSON
     * @throws IOException if the server no longer reads
     */
    private void send(@NotNull final String message) throws IOException {
        final byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        this.output.write(("Content-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        this.output.write(bytes);
        this.output.flush();
    }

    /**
     * Reads one message.
     *
     * @return the message as JSON
     * @throws IOException if the server has ended
     */
    @NotNull
    private String receive() throws IOException {
        final StringBuilder header = new StringBuilder();
        while (header.indexOf("\r\n\r\n") < 0) {
            final int next = this.input.read();
            if (next < 0) {
                throw new IOException("The server ended without an answer.");
            }
            header.append((char) next);
        }
        final Matcher length = LENGTH.matcher(header);
        if (!length.find()) {
            throw new IOException("no length in " + header);
        }
        return new String(this.input.readNBytes(Integer.parseInt(length.group(1))), StandardCharsets.UTF_8);
    }

    /**
     * Reads a list of words.
     *
     * @param json text that holds the list
     * @param name name of the list
     * @return the words
     */
    @NotNull
    private static List<String> strings(@NotNull final String json, @NotNull final String name) {
        final Matcher list = Pattern.compile("\"" + name + "\":\\s*\\[([^]]*)]").matcher(json);
        if (!list.find()) {
            throw new AssertionError("no " + name + " in " + json);
        }
        return Pattern.compile("\"([^\"]*)\"").matcher(list.group(1)).results()
                .map(word -> word.group(1)).toList();
    }

    /**
     * Writes a list of words.
     *
     * @param words the words
     * @return the list as JSON
     */
    @NotNull
    private static String array(@NotNull final List<String> words) {
        return words.stream().map(ServerProcess::quoted).collect(Collectors.joining(",", "[", "]"));
    }

    /**
     * Writes a text.
     *
     * @param text the text
     * @return the text as JSON, with its quotes
     */
    @NotNull
    private static String quoted(@NotNull final String text) {
        final StringBuilder json = new StringBuilder("\"");
        for (int offset = 0; offset < text.length(); offset++) {
            final char character = text.charAt(offset);
            if (character == '"' || character == '\\') {
                json.append('\\').append(character);
            } else if (character < ' ' || Character.isSurrogate(character)) {
                json.append(String.format("\\u%04x", (int) character));
            } else {
                json.append(character);
            }
        }
        return json.append('"').toString();
    }

    /**
     * Ends the process.
     */
    @Override
    public void close() {
        this.process.destroyForcibly();
    }

    /**
     * A part of a text with one colour.
     *
     * @param start offset of its first character
     * @param end offset after its last character
     * @param colour the colour, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Part(int start, int end, @Nullable TextAttributesKey colour) {
    }
}
