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
import java.util.HashMap;
import java.util.Map;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.netbeans.api.nbfx.terminal.TerminalRun;
import org.openide.util.NbBundle;

/**
 * The terminal of a run: a session with no shell, in which whoever started the run starts its
 * processes one after the other. The tab that shows the session closes it, and the run with it.
 */
final class DefaultTerminalRun implements TerminalRun {

    private final ExecutionService execution;
    private final TerminalSession session;
    private final boolean again;
    private volatile boolean closed;

    /**
     * @param again whether the run can be started again from its terminal, which then says so
     *              once it finished
     */
    DefaultTerminalRun(ExecutionService execution, TerminalSession session, boolean again) {
        this.execution = execution;
        this.session = session;
        this.again = again;
    }

    TerminalSession session() {
        return session;
    }

    /** The tab of the run was closed, or another run took it: what runs ends, and nothing more starts. */
    void close() {
        closed = true;
        session.close();
    }

    @Override
    public ExecutionHandle start(ExecutionDescriptor descriptor) throws IOException {
        if (closed) {
            throw new IOException(NbBundle.getMessage(DefaultTerminalRun.class, "Terminal.run.closed"));
        }
        // What a program asks of the terminal it runs in, as the shell of a terminal has it.
        Map<String, String> environment = new HashMap<>(descriptor.environment());
        environment.putIfAbsent("TERM_PROGRAM", "nbfx");
        environment.putIfAbsent("COLORTERM", "truecolor");
        ExecutionHandle process = session.run(execution, descriptor.withEnvironment(environment));
        if (closed) {
            // Closed while it started: the close found nothing to end.
            process.stop();
        }
        return process;
    }

    @Override
    public void print(String text) {
        if (text != null && !text.isEmpty()) {
            // A terminal goes to the start of the next line with a carriage return and a line feed.
            session.output(text.replace("\r\n", "\n").replace("\n", "\r\n"));
        }
    }

    @Override
    public void finish() {
        if (!session.isEnded()) {
            session.ended(again && !closed ? NbBundle.getMessage(DefaultTerminalRun.class, "Terminal.run.again") : null);
        }
    }
}
