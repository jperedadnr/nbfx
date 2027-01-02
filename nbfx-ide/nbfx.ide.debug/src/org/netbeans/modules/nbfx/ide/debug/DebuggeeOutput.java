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
package org.netbeans.modules.nbfx.ide.debug;

import java.io.IOException;
import java.io.Writer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.execution.ExecutionOutput;
import org.netbeans.api.nbfx.output.ConsolePanel;

/**
 * Takes what a debuggee writes. Its first lines are the debug agent's, up to the one that says
 * where it listens: they are read for that address and not shown. What comes after is the
 * program's, and goes to the console of the session through a writer of the console, as any
 * stream is given to one: a line at a time, and the start of a line that is not ended once
 * nothing more comes for a moment - a question the debuggee asks, with no line break after it,
 * shows. A carriage return alone ends a line: what a debuggee writes over itself with - a
 * progress, {@code 10%\r20%} - is one line after another here, where a console has no line to
 * write over.
 * <p>
 * The debuggee is started with its errors merged into its output, so everything comes through
 * {@link #output}, in the order written. Without a console the output is taken all the same.
 * The writer holds the console for as long as the debuggee writes: closed in the Output window
 * meanwhile, the console still takes what comes.
 */
final class DebuggeeOutput implements ExecutionOutput {

    private static final Logger LOG = Logger.getLogger(DebuggeeOutput.class.getName());
    private static final String ADDRESS = "address:";

    private final Writer console;
    private final CompletableFuture<Integer> port = new CompletableFuture<>();
    /** What was written before the address was found: the lines of the agent, and why it did not start. */
    private final StringBuilder seen = new StringBuilder();
    /** Where in {@link #seen} the line being read starts. */
    private int lineStart;

    /** @param console the console of the session, or {@code null} without the output service */
    DebuggeeOutput(ConsolePanel console) {
        this.console = console == null ? Writer.nullWriter() : console.writer();
    }

    @Override
    public void output(String text) {
        if (port.isDone()) {
            try {
                console.write(text);
            } catch (IOException ex) {
                LOG.log(Level.FINE, "Debuggee output not shown", ex);
            }
            return;
        }
        seen.append(text);
        if (text.endsWith("\n")) {
            Integer found = portIn(seen.substring(lineStart, seen.length() - 1));
            lineStart = seen.length();
            if (found != null) {
                port.complete(found);
            }
        }
    }

    /** The debuggee ended: one that never said where it listens did not start. */
    void ended() {
        port.completeExceptionally(new IOException("The debuggee did not start: " + seen));
    }

    /**
     * Waits for the debuggee to say where it listens.
     *
     * @return the port
     * @throws IOException when the debuggee ended without saying it, or the wait was interrupted
     */
    int awaitPort() throws IOException {
        try {
            return port.get();
        } catch (ExecutionException ex) {
            throw ex.getCause() instanceof IOException failure ? failure : new IOException(ex.getCause());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while the debuggee started", ex);
        }
    }

    /** The port {@code line} says the agent listens on, or {@code null} when it is not that line. */
    private static Integer portIn(String line) {
        int marker = line.indexOf(ADDRESS);
        if (marker < 0) {
            return null;
        }
        String address = line.substring(marker + ADDRESS.length()).trim();
        int colon = address.lastIndexOf(':');
        try {
            return Integer.valueOf((colon >= 0 ? address.substring(colon + 1) : address).trim());
        } catch (NumberFormatException ex) {
            // Not the listening line.
            return null;
        }
    }
}
