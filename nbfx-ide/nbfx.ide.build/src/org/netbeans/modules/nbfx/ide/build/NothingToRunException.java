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

/**
 * The project has nothing to run for a command, and this is why: thrown by what gives a build
 * its processes - the {@code steps} of {@link BuildProcesses#start} - in the place of an empty
 * list, which says only that the command is disabled. The message is what the user reads in
 * the output of the build, as it is and in their language: a sentence, not the name of a cause.
 *
 * @since 1.3
 */
public final class NothingToRunException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param message why nothing runs, as the user is told
     */
    public NothingToRunException(String message) {
        super(message);
    }
}
