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
package org.netbeans.api.nbfx.terminal;

import java.io.IOException;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;

/**
 * A terminal that runs what the application starts in it: one process, or several one after the
 * other - the steps of a run -, each on the pseudo-terminal, so that it reads what is typed and
 * draws as it does at a command line. {@link TerminalService#run} gives one.
 * <p>
 * Whoever started the run tells its story: it {@linkplain #print prints} what it has to say
 * between the processes, and {@linkplain #finish() finishes} the run after the last. Closing the
 * tab of the terminal ends the process running in it, and no other starts.
 * <p>
 * Every method is safe to call from any thread.
 *
 * @since 1.1
 */
public interface TerminalRun {

    /**
     * Starts a process in the terminal, as large as the terminal is: what it writes is drawn,
     * and what is typed goes to it, until it ends. One process runs at a time: the next is
     * started once the one before has ended.
     *
     * @param descriptor what to run; it runs on a pseudo-terminal whatever this says of one
     * @return the process, to wait for and to stop
     * @throws IOException when the process does not start, and once the terminal was closed
     */
    ExecutionHandle start(ExecutionDescriptor descriptor) throws IOException;

    /**
     * Writes {@code text} on the terminal, as the application's and not a program's: the command
     * about to run, how a process ended. Its lines end with a line feed; it may colour itself
     * with the escape sequences of a terminal.
     */
    void print(String text);

    /**
     * The run is over: nothing more starts in the terminal, which stays with what it shows. A
     * run that can be started again says so, and the Enter key then does.
     */
    void finish();
}
