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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.util.List;

/**
 * What the tool bar of an editor does to whole lines: shifts them a step of indentation to the
 * left or to the right, and puts them in a comment or takes them out of one. Each gives the lines
 * as they are afterwards, in the same order and as many; the editor replaces them as one edit.
 */
final class LineEdits {

    /** A step of indentation, in spaces. */
    static final int STEP = 4;

    private LineEdits() {
    }

    /** Each line a step to the right; a line with nothing on it is left as it is. */
    static List<String> shiftRight(List<String> lines) {
        String step = " ".repeat(STEP);
        return lines.stream().map(line -> line.isBlank() ? line : step + line).toList();
    }

    /** Each line a step to the left: without its first tab, or up to a step of its leading spaces. */
    static List<String> shiftLeft(List<String> lines) {
        return lines.stream().map(line -> {
            if (line.startsWith("\t")) {
                return line.substring(1);
            }
            int spaces = 0;
            while (spaces < STEP && spaces < line.length() && line.charAt(spaces) == ' ') {
                spaces++;
            }
            return line.substring(spaces);
        }).toList();
    }

    /**
     * Each line in a comment: {@code prefix} before it and {@code suffix} after it, as NetBeans
     * comments lines - at the start of the line, whatever its indentation.
     */
    static List<String> comment(List<String> lines, String prefix, String suffix) {
        return lines.stream().map(line -> prefix + line + suffix).toList();
    }

    /**
     * Each line that is a comment out of it: without the {@code prefix} its text starts with,
     * after its indentation, and without the {@code suffix} it ends with, when there is one. A
     * line that is no comment is left as it is.
     */
    static List<String> uncomment(List<String> lines, String prefix, String suffix) {
        return lines.stream().map(line -> {
            int start = 0;
            while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
                start++;
            }
            if (!line.startsWith(prefix, start)) {
                return line;
            }
            String rest = line.substring(start + prefix.length());
            if (!suffix.isEmpty()) {
                String trimmed = rest.stripTrailing();
                if (!trimmed.endsWith(suffix)) {
                    return line;
                }
                rest = trimmed.substring(0, trimmed.length() - suffix.length());
            }
            return line.substring(0, start) + rest;
        }).toList();
    }
}
