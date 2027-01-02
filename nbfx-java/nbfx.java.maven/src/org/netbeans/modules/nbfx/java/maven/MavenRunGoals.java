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
package org.netbeans.modules.nbfx.java.maven;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.netbeans.modules.nbfx.ide.build.Arguments;
import org.netbeans.modules.nbfx.java.model.MainClasses;
import org.openide.util.NbPreferences;

/**
 * What <em>Run</em> runs in a Maven project that neither maps it nor builds with a plugin known
 * to run an application: what the user answered when asked, kept in the settings of the IDE - not
 * in the project, which gets no file it did not have - by the folder of the project, and what
 * there is to offer them, from the main classes of the project's sources.
 */
final class MavenRunGoals {

    /** What the user chose: what {@code mvn} is given, and whether it is kept for the project. */
    record Choice(List<String> goals, boolean keep) {

        Choice {
            goals = List.copyOf(goals);
        }
    }

    /** Asks the user what Run runs. */
    interface Chooser {

        /**
         * Called off the user interface thread, and answers once the user did.
         *
         * @param name       the name of the project, for the question
         * @param candidates what there is to offer, each as the user would type it after {@code mvn}
         * @return the choice, or {@code null} when the user chose nothing
         * @throws IllegalStateException when there is nobody to ask: no user interface
         */
        Choice choose(String name, List<String> candidates);
    }

    private static final Logger LOG = Logger.getLogger(MavenRunGoals.class.getName());
    private static final int MAX_FILES = 5000;
    private static final int MAX_CANDIDATES = 20;
    private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(");
    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");

    private MavenRunGoals() {
    }

    /** What is kept for the project at {@code dir}, or {@code null} when nothing is. */
    static List<String> kept(Path dir) {
        try {
            return split(preferences().get(key(dir), ""));
        } catch (RuntimeException ex) {
            LOG.log(Level.FINE, "The settings are not read", ex);
            return null;
        }
    }

    /** Keeps {@code goals} for the project at {@code dir}; {@code null} or none forgets what was kept. */
    static void keep(Path dir, List<String> goals) {
        try {
            if (goals == null || goals.isEmpty()) {
                preferences().remove(key(dir));
            } else {
                preferences().put(key(dir), line(goals));
            }
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "What Run runs in " + dir + " is not kept", ex);
        }
    }

    /**
     * {@code text} as what {@code mvn} is given, a word each; {@code null} when it has no word.
     * A word with blanks in it is written between quotes, as everywhere the arguments of a
     * build are a line to write in: {@code -Dexec.args="a b"} is one argument.
     */
    static List<String> split(String text) {
        List<String> words = Arguments.parse(text);
        return words.isEmpty() ? null : List.copyOf(words);
    }

    /** {@code goals} as the line that {@link #split} reads back as them; empty for none. */
    static String line(List<String> goals) {
        return goals == null ? "" : Arguments.format(goals);
    }

    /** The main classes of a source root that the index of the Java sources knows; another one in tests. */
    static volatile Function<Path, List<String>> index = MainClasses::indexed;

    /**
     * What to offer for the project whose sources are in {@code sources}: a line for each class
     * with a {@code main} method there, which runs it with the exec plugin - Maven finds that
     * plugin by its prefix, in the POM or not. The classes are those the index of the Java
     * sources knows, which costs no reading of them; where it knows none - the sources are being
     * scanned, or their project is not open - they are {@linkplain #scanned read}. No more than
     * {@value #MAX_CANDIDATES} lines are offered: in a project with more, the user writes theirs.
     */
    static List<String> candidates(Path sources) {
        if (!Files.isDirectory(sources)) {
            return new ArrayList<>();
        }
        List<String> known;
        try {
            known = index.apply(sources);
        } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.FINE, "No index of " + sources, ex);
            known = List.of();
        }
        if (known.isEmpty()) {
            return scanned(sources);
        }
        List<String> candidates = new ArrayList<>();
        for (String type : known) {
            if (candidates.size() < MAX_CANDIDATES) {
                candidates.add("compile exec:java -Dexec.mainClass=" + type);
            }
        }
        candidates.sort(null);
        return candidates;
    }

    /**
     * The lines {@link #candidates} offers, from the sources read as text: what is in a comment
     * or in a string is no {@code main}, and what the text cannot tell - a {@code main} that is
     * not the one of an application - is still offered, in a line the user can change. No more
     * than the first {@value #MAX_FILES} source files are read.
     */
    static List<String> scanned(Path sources) {
        List<String> candidates = new ArrayList<>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java")).limit(MAX_FILES)::iterator) {
                String name = file.getFileName().toString();
                if (candidates.size() >= MAX_CANDIDATES || name.equals("module-info.java") || name.equals("package-info.java")) {
                    continue;
                }
                String text;
                try {
                    text = code(Files.readString(file, StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException ex) {
                    // Not text in this encoding, or gone: nothing to offer from it.
                    continue;
                }
                if (MAIN.matcher(text).find()) {
                    Matcher in = PACKAGE.matcher(text);
                    String type = name.substring(0, name.length() - ".java".length());
                    candidates.add("compile exec:java -Dexec.mainClass=" + (in.find() ? in.group(1) + "." : "") + type);
                }
            }
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.FINE, "Cannot list " + sources, ex);
        }
        candidates.sort(null);
        return candidates;
    }

    /**
     * {@code source} without its comments, and without what its strings, text blocks and
     * character literals hold: blanks in their place, and the line breaks kept.
     */
    static String code(String source) {
        StringBuilder code = new StringBuilder(source.length());
        int length = source.length();
        int at = 0;
        while (at < length) {
            char c = source.charAt(at);
            int end;
            if (source.startsWith("//", at)) {
                end = source.indexOf('\n', at);
                end = end < 0 ? length : end;
            } else if (source.startsWith("/*", at)) {
                end = source.indexOf("*/", at + 2);
                end = end < 0 ? length : end + 2;
            } else if (source.startsWith("\"\"\"", at)) {
                end = closing(source, at + 3, "\"\"\"", false);
            } else if (c == '"' || c == '\'') {
                end = closing(source, at + 1, String.valueOf(c), true);
            } else {
                code.append(c);
                at++;
                continue;
            }
            for (; at < end; at++) {
                code.append(source.charAt(at) == '\n' ? '\n' : ' ');
            }
        }
        return code.toString();
    }

    /** The index after {@code quote} closes what starts at {@code from}; one not closed ends with its line, or with the text. */
    private static int closing(String source, int from, String quote, boolean inLine) {
        for (int at = from; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '\\') {
                at++;
            } else if (inLine && c == '\n') {
                return at;
            } else if (source.startsWith(quote, at)) {
                return at + quote.length();
            }
        }
        return source.length();
    }

    private static Preferences preferences() {
        return NbPreferences.forModule(MavenRunGoals.class).node("runGoals");
    }

    /** A key for {@code dir}: a path is longer than the settings let a key be. */
    private static String key(Path dir) {
        String path = dir.toAbsolutePath().normalize().toString();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 20);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
