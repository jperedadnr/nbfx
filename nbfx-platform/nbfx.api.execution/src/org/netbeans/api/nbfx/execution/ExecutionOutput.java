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
package org.netbeans.api.nbfx.execution;

/**
 * Takes what a process writes, as text. The text comes a line at a time, each ended with a line
 * feed however its writer ended it - a line feed, a carriage return or both. The start of a
 * line whose rest does not come for a moment is given as it is, with no line feed: a process
 * asking its user something writes the question and waits on the same line. The rest of that
 * line comes later, ended as any other; the last line of a stream is ended even when its writer
 * did not end it.
 * <p>
 * The methods are called on threads of the service, never two at a time for one stream. The two
 * streams are read apart, so a line of one may come slightly before or after its neighbour of
 * the other; a process {@linkplain ExecutionDescriptor#withErrorsMerged started with its errors
 * merged} keeps the order it wrote them in. The text is as the process wrote it, with the
 * escape sequences of a tool that colours its output.
 * <p>
 * The output of a process on a {@linkplain ExecutionDescriptor#withPty pseudo-terminal} is for
 * a terminal to draw, and is not read as lines: the text comes as the process wrote it, in
 * the pieces it was read in, with its carriage returns, its line feeds and its escape
 * sequences, and with what was typed where the terminal echoes it. All of it is output; nothing
 * comes as an error.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface ExecutionOutput {

    /** {@code text} was written to the output stream. */
    void output(String text);

    /** {@code text} was written to the error stream. By default it is taken as output. */
    default void error(String text) {
        output(text);
    }
}
