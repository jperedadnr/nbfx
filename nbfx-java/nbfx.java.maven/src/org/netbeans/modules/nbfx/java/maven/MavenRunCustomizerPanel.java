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

import java.nio.file.Path;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import org.netbeans.api.project.Project;
import org.netbeans.modules.nbfx.ide.project.customizer.CustomizerPanel;
import org.openide.filesystems.FileUtil;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

/**
 * Maven "Build / Run" category: what <em>Run</em> gives {@code mvn} in a project that does not
 * map it in an {@code nbactions.xml} - what the user answered when Run asked, to change or to
 * forget. It is a setting of the IDE for the project, and writes nothing to the project.
 */
@ServiceProvider(service = CustomizerPanel.class)
public final class MavenRunCustomizerPanel implements CustomizerPanel {

    private TextField goals;
    private String initial;

    @Override
    public String projectTypeId() {
        return "maven";
    }

    @Override
    public String id() {
        return "build.run";
    }

    @Override
    public String parentId() {
        return "build";
    }

    @Override
    public String displayName() {
        return NbBundle.getMessage(MavenRunCustomizerPanel.class, "Run.displayName");
    }

    @Override
    public int position() {
        return 200;
    }

    @Override
    public Node createPanel(Project project) {
        Path dir = dirOf(project);
        List<String> kept = dir == null ? null : MavenRunGoals.kept(dir);
        initial = MavenRunGoals.line(kept);
        goals = new TextField(initial);
        goals.setPromptText(NbBundle.getMessage(MavenRunCustomizerPanel.class, "Run.goals.prompt"));
        Label note = new Label(NbBundle.getMessage(MavenRunCustomizerPanel.class, "Run.goals.note"));
        note.setWrapText(true);
        return new VBox(8, new Label(NbBundle.getMessage(MavenRunCustomizerPanel.class, "Run.goals")), goals, note);
    }

    @Override
    public boolean isChanged() {
        return goals != null && !initial.equals(goals.getText().strip());
    }

    @Override
    public void apply(Project project) {
        Path dir = dirOf(project);
        if (dir != null && isChanged()) {
            MavenRunGoals.keep(dir, MavenRunGoals.split(goals.getText()));
            initial = goals.getText().strip();
        }
    }

    private static Path dirOf(Project project) {
        java.io.File dir = FileUtil.toFile(project.getProjectDirectory());
        return dir == null ? null : dir.toPath();
    }
}
