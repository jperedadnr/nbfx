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
package org.netbeans.modules.nbfx.ide.build;

import java.util.ArrayList;
import java.util.List;

/**
 * The arguments of a build tool as one line of text, for the user to change, and back: words
 * apart by blanks, a word with blanks in it between quotes, single or double. Nothing else is
 * special - no escapes, no variables -, so a Windows path stays as it is. For every place that
 * shows the user what a tool is given as a line to write in, so that all of them read it alike.
 *
 * @since 1.3
 */
public final class Arguments {

    private Arguments() {
    }

    /** The words of {@code line}; quotes keep the blanks between them and are not part of the word. */
    public static List<String> parse(String line) {
        List<String> words = new ArrayList<>();
        if (line == null) {
            return words;
        }
        StringBuilder word = new StringBuilder();
        boolean inWord = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    word.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
                inWord = true;
            } else if (Character.isWhitespace(c)) {
                if (inWord) {
                    words.add(word.toString());
                    word.setLength(0);
                    inWord = false;
                }
            } else {
                word.append(c);
                inWord = true;
            }
        }
        if (inWord) {
            words.add(word.toString());
        }
        return words;
    }

    /** {@code words} as a line that {@link #parse} reads back as them. */
    public static String format(List<String> words) {
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(quoted(word));
        }
        return line.toString();
    }

    private static String quoted(String word) {
        boolean plain = !word.isEmpty();
        for (int i = 0; plain && i < word.length(); i++) {
            char c = word.charAt(i);
            plain = !Character.isWhitespace(c) && c != '"' && c != '\'';
        }
        if (plain) {
            return word;
        }
        if (word.indexOf('"') < 0) {
            return '"' + word + '"';
        }
        if (word.indexOf('\'') < 0) {
            return '\'' + word + '\'';
        }
        // Both kinds of quotes: each stretch between the quotes it can be in.
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (from < word.length()) {
            int doubleQuote = word.indexOf('"', from);
            if (doubleQuote < 0) {
                out.append('"').append(word, from, word.length()).append('"');
                break;
            }
            if (doubleQuote > from) {
                out.append('"').append(word, from, doubleQuote).append('"');
            }
            int end = doubleQuote;
            while (end < word.length() && word.charAt(end) == '"') {
                end++;
            }
            out.append('\'').append(word, doubleQuote, end).append('\'');
            from = end;
        }
        return out.toString();
    }
}
