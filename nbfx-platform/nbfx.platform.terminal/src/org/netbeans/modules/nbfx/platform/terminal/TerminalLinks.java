/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.nbfx.platform.terminal;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.application.Platform;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

/**
 * The links of a terminal: what the text under the mouse leads to, and how it is followed.
 * <p>
 * A link is, in this order: the one its program made of the text (OSC 8, "Hyperlinks in
 * terminal emulators"); an address of the web written in it; or the path of a file that is
 * there, with the line and the column that may follow it after colons, as compilers and
 * {@code grep -n} write them. A path that does not start at the root or at the home folder is
 * of the folder the shell of the terminal is in, as far as the session knows it
 * ({@link TerminalSession#directory()}).
 * <p>
 * An address opens in the browser of the system, and a file in the editor, at its line. Only
 * {@code http}, {@code https} and {@code mailto} addresses are followed, and {@code file} ones
 * as files: what a program writes on a terminal does not get to start anything else.
 */
final class TerminalLinks {

    private static final Logger LOG = Logger.getLogger(TerminalLinks.class.getName());

    /**
     * A stretch of text that leads somewhere: from a line and a column to before another, the
     * lines counted from the oldest kept, and either an address or a file with its line and
     * column, each from 1 or 0 when it has none.
     */
    record Link(int fromLine, int fromColumn, int toLine, int toColumn, String uri, Path file, int line, int column) {

        boolean covers(int number, int at) {
            return (number > fromLine || number == fromLine && at >= fromColumn)
                    && (number < toLine || number == toLine && at < toColumn);
        }
    }

    /** Follows a link. */
    interface Opener {

        /** Opens an address of the web in the browser of the system. */
        void browse(String uri);

        /** Opens a file in the editor, at a line and a column, each from 1 or 0 for none. */
        void edit(Path file, int line, int column);
    }

    private static final Pattern ADDRESS = Pattern.compile("(?:https?://|mailto:|file://)[^\\s<>\"`]+");
    /** What a path is written with, and the colons of its line and column. */
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final String PATH_CHARACTERS = WINDOWS ? "_-./~@%+#=:,\\" : "_-./~@%+#=:,";
    private static final Pattern PLACE = Pattern.compile("^(.+?)(?::(\\d+))?(?::(\\d+))?:?$");

    private TerminalLinks() {
    }

    static TerminalLine lineAt(TerminalScreen screen, int number) {
        int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
        return number < kept ? screen.scrollbackLine(number) : screen.line(number - kept);
    }

    /**
     * The link at a cell, or {@code null}.
     *
     * @param number    the line of the cell, counted from the oldest kept
     * @param column    its column
     * @param directory the folder a path that is not whole is of; {@code null} when not known
     */
    static Link at(TerminalScreen screen, int number, int column, Path directory) {
        int total = (screen.isAlternate() ? 0 : screen.scrollbackSize()) + screen.rows();
        if (number < 0 || number >= total) {
            return null;
        }
        TerminalLine line = lineAt(screen, number);
        if (column < 0 || column >= line.columns()) {
            return null;
        }
        int made = line.link(column);
        if (made != 0) {
            // The link of its program: the cells of it on this row.
            int from = column;
            while (from > 0 && line.link(from - 1) == made) {
                from--;
            }
            int to = column + 1;
            while (to < line.columns() && line.link(to) == made) {
                to++;
            }
            return followed(number, from, number, to, screen.link(made));
        }
        // The text of the line, with those it goes on from and in, and where each character of it is.
        int first = number;
        while (first > 0 && lineAt(screen, first - 1).isWrapped()) {
            first--;
        }
        StringBuilder text = new StringBuilder();
        int[] lines = new int[256];
        int[] columns = new int[256];
        int under = -1;
        boolean goesOn = true;
        for (int at = first; goesOn && at < total; at++) {
            TerminalLine part = lineAt(screen, at);
            goesOn = part.isWrapped();
            int end = goesOn ? part.columns() : part.length();
            for (int c = 0; c < end; c++) {
                if ((part.attributes(c) & CellStyle.WIDE_REST) != 0) {
                    continue;
                }
                String cell = part.text(c);
                if (text.length() + cell.length() > lines.length) {
                    lines = java.util.Arrays.copyOf(lines, 2 * (text.length() + cell.length()));
                    columns = java.util.Arrays.copyOf(columns, lines.length);
                }
                if (at == number && c <= column) {
                    under = text.length();
                }
                for (int i = 0; i < cell.length(); i++) {
                    lines[text.length() + i] = at;
                    columns[text.length() + i] = c;
                }
                text.append(cell);
            }
        }
        if (under < 0 || lines[under] != number || columns[under] != column && columns[under] + 1 != column) {
            return null;
        }
        Matcher address = ADDRESS.matcher(text);
        while (address.find()) {
            int end = endOfAddress(text, address.start(), address.end());
            if (under >= address.start() && under < end) {
                return followed(lines[address.start()], columns[address.start()], lines[end - 1], columns[end - 1] + 1,
                        text.substring(address.start(), end));
            }
        }
        // The word under the mouse, as a path is written.
        if (!isPathCharacter(text.charAt(under))) {
            return null;
        }
        int from = under;
        while (from > 0 && isPathCharacter(text.charAt(from - 1))) {
            from--;
        }
        int to = under + 1;
        while (to < text.length() && isPathCharacter(text.charAt(to))) {
            to++;
        }
        while (to > under + 1 && ".,:".indexOf(text.charAt(to - 1)) >= 0) {
            // The full stop of a sentence, the colon before what a compiler says.
            to--;
        }
        Matcher place = PLACE.matcher(text.substring(from, to));
        if (!place.matches()) {
            return null;
        }
        Path file = resolve(place.group(1), directory);
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        return new Link(lines[from], columns[from], lines[to - 1], columns[to - 1] + 1, null, file,
                number(place.group(2)), number(place.group(3)));
    }

    private static boolean isPathCharacter(char c) {
        return Character.isLetterOrDigit(c) || PATH_CHARACTERS.indexOf(c) >= 0;
    }

    private static int number(String digits) {
        try {
            return digits == null ? 0 : Integer.parseInt(digits);
        } catch (NumberFormatException tooLong) {
            return 0;
        }
    }

    /** Where an address ends: before the punctuation of the sentence it is in, and a bracket that closes one opened before it. */
    private static int endOfAddress(CharSequence text, int start, int end) {
        while (end > start) {
            char last = text.charAt(end - 1);
            if (".,;:!?'".indexOf(last) >= 0) {
                end--;
            } else if (last == ')' || last == ']' || last == '}') {
                char open = last == ')' ? '(' : last == ']' ? '[' : '{';
                if (text.subSequence(start, end).toString().indexOf(open) >= 0) {
                    break;
                }
                end--;
            } else {
                break;
            }
        }
        return end;
    }

    /** A link to an address: one that is followed, a file for a {@code file} one that is there, or nothing. */
    private static Link followed(int fromLine, int fromColumn, int toLine, int toColumn, String uri) {
        if (uri == null) {
            return null;
        }
        String scheme = uri.contains(":") ? uri.substring(0, uri.indexOf(':')).toLowerCase(Locale.ROOT) : "";
        switch (scheme) {
            case "http", "https", "mailto" -> {
                return new Link(fromLine, fromColumn, toLine, toColumn, uri, null, 0, 0);
            }
            case "file" -> {
                try {
                    // Of this machine only: the host a program names is not asked for a file.
                    Path file = WorkingDirectory.local(new URI(uri).getPath());
                    return Files.isRegularFile(file) ? new Link(fromLine, fromColumn, toLine, toColumn, null, file, 0, 0) : null;
                } catch (URISyntaxException | RuntimeException ex) {
                    return null;
                }
            }
            default -> {
                return null;
            }
        }
    }

    private static Path resolve(String written, Path directory) {
        try {
            if (written.equals("~") || written.startsWith("~/")) {
                return Path.of(System.getProperty("user.home", "")).resolve(written.length() > 2 ? written.substring(2) : "").normalize();
            }
            Path path = Path.of(written);
            if (path.isAbsolute()) {
                return path.normalize();
            }
            return directory == null ? null : directory.resolve(path).normalize();
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    /** Follows links with the browser of the system and the editor of the application. */
    static final Opener DEFAULT = new Opener() {

        @Override
        public void browse(String uri) {
            ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
            if (execution == null) {
                return;
            }
            boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
            // The address is an argument of its own, and no part of a command line: on Windows
            // it is given to what opens an address there, and not to a command prompt, which
            // would read the ampersands of an address as its own.
            List<String> command = WINDOWS ? List.of("rundll32.exe", "url.dll,FileProtocolHandler", uri)
                    : List.of(mac ? "open" : "xdg-open", uri);
            try {
                execution.start(ExecutionDescriptor.of(command,
                        Path.of(System.getProperty("user.home", "."))), text -> { });
            } catch (IOException | RuntimeException ex) {
                LOG.log(Level.INFO, "Cannot open " + uri, ex);
            }
        }

        @Override
        public void edit(Path file, int line, int column) {
            ContentManager editors = Lookup.getDefault().lookup(ContentManager.class);
            if (editors == null) {
                return;
            }
            // The file is read to tell where its line is: not on the thread of the click.
            Thread opening = new Thread(() -> {
                FileObject source = FileUtil.toFileObject(file.toFile());
                if (source == null) {
                    return;
                }
                int offset = line <= 0 ? -1 : offsetOf(source, line, column);
                Platform.runLater(() -> {
                    if (offset < 0) {
                        editors.openFile(source, (javafx.scene.Node) null);
                    } else {
                        editors.openFile(source, offset, offset);
                    }
                });
            }, "nbfx-terminal-link");
            opening.setDaemon(true);
            opening.start();
        }
    };

    private static int offsetOf(FileObject source, int line, int column) {
        try {
            // As the editor reads it; a line break is one character there, however the file writes it.
            return offset(source.asText().replace("\r\n", "\n").replace('\r', '\n'), line, column);
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Cannot read " + source, ex);
            return 0;
        }
    }

    /** The offset in {@code text} of column {@code column} of line {@code line}, both from 1; of the start of the line without a column. */
    static int offset(String text, int line, int column) {
        int start = 0;
        for (int at = 1; at < line; at++) {
            int lineBreak = text.indexOf('\n', start);
            if (lineBreak < 0) {
                return text.length();
            }
            start = lineBreak + 1;
        }
        int end = text.indexOf('\n', start);
        if (end < 0) {
            end = text.length();
        }
        return Math.min(end, start + Math.max(0, column - 1));
    }
}
