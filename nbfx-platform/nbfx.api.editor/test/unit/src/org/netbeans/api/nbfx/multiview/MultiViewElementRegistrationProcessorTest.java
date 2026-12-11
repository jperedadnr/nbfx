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
package org.netbeans.api.nbfx.multiview;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.netbeans.api.nbfx.layer.LayerPaths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the processor of {@code @MultiViewElementRegistration} and the layer path its reader,
 * {@link MultiViews}, uses.
 */
public class MultiViewElementRegistrationProcessorTest {

    private static final String PROCESSOR =
            "org.netbeans.modules.nbfx.api.editor.processors.MultiViewElementRegistrationProcessor";

    private static final String HEAD =
            "package demo;\n"
            + "import org.netbeans.spi.nbfx.multiview.*;\n"
            + "import org.openide.util.Lookup;\n"
            + "import javafx.scene.Node;\n";

    private static final String SOURCE = HEAD
            + "@MultiViewElementRegistration(mimeType = {\"\", \"text/x-java\"}, id = \"demo.history\","
            + " displayName = \"History\", position = 1000)\n"
            + "public class DemoHistory implements MultiViewElement {\n"
            + "    public DemoHistory(Lookup context) { }\n"
            + "    public Node getNode() { return null; }\n"
            + "}\n";

    @Test
    public void generatesAnEntryForEachMimeType() throws Exception {
        String xml = compile(Map.of("demo/DemoHistory.java", SOURCE));

        assertLayerPath(xml, LayerPaths.MULTIVIEWS);
        assertTrue(xml, xml.contains("<folder name=\"text\">"));
        assertTrue(xml, xml.contains("<folder name=\"x-java\">"));
        assertTrue(xml, count(xml, "name=\"demo.history.instance\"") == 2);
        assertTrue(xml, xml.contains("name=\"instanceClass\" stringvalue=\"demo.DemoHistory\""));
        assertTrue(xml, xml.contains("name=\"displayName\" stringvalue=\"History\""));
        assertTrue(xml, xml.contains("intvalue=\"1000\" name=\"position\""));
        assertFalse("no icon, no attribute", xml.contains("iconBase"));
    }

    @Test
    public void theIdDefaultsToTheClassAndAConstructorWithNothingWillDo() throws Exception {
        String source = HEAD
                + "public class Outer {\n"
                + "    @MultiViewElementRegistration(mimeType = \"text/x-fxml+xml\", displayName = \"Visual\")\n"
                + "    public static class Visual implements MultiViewElement {\n"
                + "        public Node getNode() { return null; }\n"
                + "    }\n"
                + "}\n";

        String xml = compile(Map.of("demo/Outer.java", source));

        assertTrue(xml, xml.contains("<folder name=\"x-fxml+xml\">"));
        assertTrue(xml, xml.contains("name=\"demo.Outer$Visual.instance\""));
        assertTrue(xml, xml.contains("name=\"instanceClass\" stringvalue=\"demo.Outer$Visual\""));
    }

    @Test
    public void rejectsWhatIsNoElement() {
        assertRejected("MultiViewElement", HEAD
                + "@MultiViewElementRegistration(mimeType = \"\", displayName = \"Bad\")\n"
                + "public class Bad { }\n");
    }

    @Test
    public void rejectsAnElementATabCannotCreate() {
        assertRejected("constructor", HEAD
                + "@MultiViewElementRegistration(mimeType = \"\", displayName = \"Bad\")\n"
                + "public class Bad implements MultiViewElement {\n"
                + "    public Bad(String name) { }\n"
                + "    public Node getNode() { return null; }\n"
                + "}\n");
        assertRejected("public", HEAD
                + "@MultiViewElementRegistration(mimeType = \"\", displayName = \"Bad\")\n"
                + "class Bad implements MultiViewElement {\n"
                + "    public Node getNode() { return null; }\n"
                + "}\n");
        assertRejected("abstract", HEAD
                + "@MultiViewElementRegistration(mimeType = \"\", displayName = \"Bad\")\n"
                + "public abstract class Bad implements MultiViewElement { }\n");
    }

    @Test
    public void rejectsNoMimeTypeAndWhatIsNone() {
        assertRejected("mimeType", HEAD
                + "@MultiViewElementRegistration(mimeType = {}, displayName = \"Bad\")\n"
                + "public class Bad implements MultiViewElement {\n"
                + "    public Node getNode() { return null; }\n"
                + "}\n");
        assertRejected("Not a MIME type", HEAD
                + "@MultiViewElementRegistration(mimeType = \"../Views\", displayName = \"Bad\")\n"
                + "public class Bad implements MultiViewElement {\n"
                + "    public Node getNode() { return null; }\n"
                + "}\n");
        assertRejected("id", HEAD
                + "@MultiViewElementRegistration(mimeType = \"\", id = \"a/b\", displayName = \"Bad\")\n"
                + "public class Bad implements MultiViewElement {\n"
                + "    public Node getNode() { return null; }\n"
                + "}\n");
    }

    private static void assertRejected(String expected, String source) {
        AssertionError rejected = assertThrows(AssertionError.class,
                () -> compile(Map.of("demo/Bad.java", source)));
        assertTrue(rejected.getMessage(), rejected.getMessage().contains(expected));
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            count++;
        }
        return count;
    }

    private static void assertLayerPath(String xml, String path) {
        for (String segment : path.split("/")) {
            assertTrue("layer path " + path + " missing segment " + segment + " in:\n" + xml,
                    xml.contains("name=\"" + segment + "\""));
        }
    }

    private static String compile(Map<String, String> sources) throws Exception {
        Path dir = Files.createTempDirectory("nbfx-multiview-processor-test");
        List<Path> files = new ArrayList<>();
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = dir.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            files.add(file);
        }
        Path out = dir.resolve("out");
        Files.createDirectories(out);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull("no system Java compiler", compiler);
        String classpath = System.getProperty("java.class.path");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        StringWriter output = new StringWriter();
        boolean success;
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(files);
            success = Boolean.TRUE.equals(compiler.getTask(output, fileManager, diagnostics,
                    List.of("-classpath", classpath, "-processorpath", classpath,
                            "-processor", PROCESSOR, "-d", out.toString()),
                    null, units).call());
        }
        assertTrue("compilation failed: " + output + diagnostics.getDiagnostics(), success);
        Path layer = out.resolve("META-INF/generated-layer.xml");
        assertTrue("generated layer missing", Files.exists(layer));
        return Files.readString(layer);
    }
}
