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
package org.netbeans.modules.nbfx.platform.execution;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Reads a stream of a process as lines of text, giving the start of a line that is not ended
 * yet once nothing more comes for a moment.
 */
final class LinePump {

    /** How long a line that is not ended waits for its rest before what there is of it is given, in milliseconds. */
    private static final int PARTIAL_LINE_WAIT = 60;

    private LinePump() {
    }

    /**
     * Gives the lines of {@code stream}, read as UTF-8, to {@code taker} until it ends; a read
     * error ends it too. A line ends at {@code \n}, {@code \r} or {@code \r\n}, and is given
     * ended with {@code \n}. The start of a line whose rest does not come within
     * {@link #PARTIAL_LINE_WAIT} is given as it is, with no line break, and its rest later.
     */
    static void pump(InputStream stream, Consumer<String> taker) {
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            StringBuilder line = new StringBuilder();
            char[] buffer = new char[8192];
            boolean afterReturn = false;
            // Whether the start of the line being read was given already.
            boolean started = false;
            while (true) {
                if (line.length() > 0 && !moreComes(reader)) {
                    taker.accept(line.toString());
                    line.setLength(0);
                    started = true;
                }
                int read = reader.read(buffer);
                if (read < 0) {
                    break;
                }
                for (int i = 0; i < read; i++) {
                    char c = buffer[i];
                    if (c == '\n' && afterReturn) {
                        afterReturn = false;
                        continue;
                    }
                    afterReturn = c == '\r';
                    if (c == '\n' || c == '\r') {
                        taker.accept(line.append('\n').toString());
                        line.setLength(0);
                        started = false;
                    } else {
                        line.append(c);
                    }
                }
            }
            if (line.length() > 0 || started) {
                // The last line, which its writer did not end.
                taker.accept(line.append('\n').toString());
            }
        } catch (IOException ex) {
            // The process went away: what was read was given.
        }
    }

    /** Whether {@code reader} has more to read now or within {@link #PARTIAL_LINE_WAIT}. */
    private static boolean moreComes(Reader reader) throws IOException {
        for (int waited = 0; waited < PARTIAL_LINE_WAIT; waited += 10) {
            if (reader.ready()) {
                return true;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return true;
            }
        }
        return reader.ready();
    }
}
