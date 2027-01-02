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
package org.netbeans.modules.nbfx.ide.project.actions;

import org.netbeans.modules.nbfx.ide.actions.IdeActionIds;

import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.BUILD;
import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.CLEAN;
import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.CLEAN_BUILD;
import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.JAVADOC;
import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.RUN;
import static org.netbeans.modules.nbfx.ide.actions.IdeActionIds.TEST;

import org.netbeans.api.nbfx.actions.ActionReference;
import org.netbeans.api.nbfx.views.MenuRegistration;

/**
 * Declares the Build menu entries in the layer, so the menu is assembled from registrations. The
 * processor writes {@code NbFx/Menus/Build/*.ref}, which the window reads.
 * <p>
 * This class carries metadata only; it is never instantiated.
 */
@MenuRegistration(id = "Build", displayName = "#Menu.build", position = 40)
@ActionReference(id = BUILD, path = "Menus/Build", position = 10)
@ActionReference(id = CLEAN_BUILD, path = "Menus/Build", position = 20)
@ActionReference(id = CLEAN, path = "Menus/Build", position = 30, separatorBefore = true)
@ActionReference(id = TEST, path = "Menus/Build", position = 40, separatorBefore = true)
@ActionReference(id = RUN, path = "Menus/Build", position = 50, separatorBefore = true)
@ActionReference(id = BuildCommandsProvider.RUN_IN_TERMINAL, path = "Menus/Build", position = 52)
@ActionReference(id = BuildCommandsProvider.RUN_IN_OUTPUT, path = "Menus/Build", position = 54)
@ActionReference(id = JAVADOC, path = "Menus/Build", position = 60, separatorBefore = true)
final class BuildMenuRegistrations {

    private BuildMenuRegistrations() {
    }
}
