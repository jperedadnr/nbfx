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
package org.netbeans.modules.nbfx.java.editor.processor.semantics;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.SourceUtils;
import org.netbeans.api.nbfx.editor.TextPosResult;
import org.netbeans.api.nbfx.editor.TokenCategory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Verifies what {@link JavaUnusedAnalyzer} says of a source compiled with javac: which of what it
 * declares is never used and why, and the warning over its name with the message of NetBeans. A
 * warning reads here as {@code line:from-to message}, with the line and the columns from 0.
 */
public class JavaUnusedAnalyzerTest {

    @Test
    public void aLocalVariableNeverReadIsToldOfOverItsName() throws Exception {
        assertEquals(List.of("3:12-18 Variable unread is never read"), warnings("""
                class A {
                    void m() {
                        int used = 1;
                        int unread = 2;
                        System.out.println(used);
                    }
                }
                """));
    }

    @Test
    public void aLocalVariableIsToldOfByWhatItLacks() throws Exception {
        assertEquals(List.of(
                "2:12-19 Variable nothing is neither read or written to",
                "3:12-21 Variable unwritten is never written to",
                "4:15-21 Variable unread is never read",
                "6:12-19 Variable counted is never read",
                "10:20-24 Variable each is never read",
                "12:12-18 Variable hidden is never read"), warnings("""
                class A {
                    int m(java.util.List<String> names, Object o) {
                        int nothing;
                        int unwritten;
                        String unread = "x";
                        unread = "y";
                        int counted = 0;
                        counted += 1;
                        int kept = 0;
                        int total = (kept += 1);
                        for (String each : names) {
                        }
                        var hidden = names.size();
                        for (String name : names) {
                            total += name.length();
                        }
                        return total + unwritten;
                    }
                }
                """));
    }

    @Test
    public void whatIsNotToldOfAmongLocalVariables() throws Exception {
        assertEquals(List.of(), warnings("""
                class A {
                    public void open(String unusedButPublic) {
                    }
                    void m(Object o) {
                        try {
                            o.wait();
                        } catch (InterruptedException ignored) {
                        }
                        Runnable r = () -> { };
                        java.util.function.Function<String, String> f = s -> "";
                        r.run();
                        f.apply("");
                        if (o instanceof String s) {
                            System.out.println(s);
                        }
                        int _ = o.hashCode();
                    }
                }
                """));
    }

    @Test
    public void aParameterIsToldOfOnlyInAPrivateMethodWithABody() throws Exception {
        assertEquals(List.of("1:37-43 Variable unused is never read"), warnings("""
                abstract class A {
                    private int twice(int value, int unused) {
                        return value * 2;
                    }
                    int four(int ignored) {
                        return twice(2, 0);
                    }
                    abstract void later(int ignored);
                }
                """));
    }

    @Test
    public void aPrivateFieldNeverReadIsToldOf() throws Exception {
        assertEquals(List.of(
                "1:16-22 Variable unread is never read",
                "2:16-23 Variable stashed is never read"), warnings("""
                class A {
                    private int unread;
                    private int stashed = 1;
                    private int read;
                    int open;
                    protected int inherited;
                    void set(int value) {
                        stashed = value;
                        this.read = value;
                    }
                    int get() {
                        return read;
                    }
                }
                """));
    }

    @Test
    public void aPrivateMethodNeverUsedIsToldOf() throws Exception {
        assertEquals(List.of(
                "1:17-23 unused is never used",
                "5:16-22 itself is never used"), warnings("""
                class A {
                    private void unused() {
                    }
                    private void used() {
                    }
                    private int itself(int n) {
                        return n == 0 ? 0 : itself(n - 1);
                    }
                    private static void referred() {
                    }
                    void open() {
                        used();
                        Runnable r = A::referred;
                        r.run();
                    }
                    void neverCalledButNotPrivate() {
                    }
                }
                """));
    }

    @Test
    public void aPrivateConstructorNeverUsedIsToldOfUnlessItKeepsAUtilityClassFromBeingMade() throws Exception {
        assertEquals(List.of("2:12-13 Constructor is never used"), warnings("""
                class A {
                    private final int value;
                    private A() {
                        this.value = 0;
                    }
                    A(int value) {
                        this.value = value;
                    }
                    int value() {
                        return value;
                    }
                }
                final class Utility {
                    private Utility() {
                    }
                    static int one() {
                        return 1;
                    }
                }
                """));
    }

    @Test
    public void aPrivateTypeNeverUsedIsToldOf() throws Exception {
        assertEquals(List.of(
                "1:25-31 Unused is never used",
                "5:19-24 Spare is never used"), warnings("""
                class A {
                    private static class Unused {
                    }
                    private static class Used {
                    }
                    private record Spare(int value) {
                    }
                    private record Pair(int left, int right) {
                    }
                    Object make() {
                        return new Used().hashCode() + new Pair(1, 2).left();
                    }
                }
                """));
    }

    @Test
    public void whatSerializationLooksForByNameIsNotToldOf() throws Exception {
        assertEquals(List.of("9:30-46 Variable serialVersionUID is never read"), warnings("""
                class A implements java.io.Serializable {
                    private static final long serialVersionUID = 1L;
                    private void writeObject(java.io.ObjectOutputStream out) {
                    }
                    private Object readResolve() {
                        return this;
                    }
                }
                class Plain {
                    private static final long serialVersionUID = 1L;
                }
                """));
    }

    @Test
    public void whatIsLookedUpWithMethodHandlesIsNotToldOf() throws Exception {
        assertEquals(List.of("5:17-22 other is never used"), warnings("""
                import java.lang.invoke.MethodHandles;
                import java.lang.invoke.MethodType;
                class A {
                    private void found() {
                    }
                    private void other() {
                    }
                    Object find() throws Exception {
                        return MethodHandles.lookup().findVirtual(A.class, "found", MethodType.methodType(void.class));
                    }
                }
                """));
    }

    @Test
    public void aTextThatIsTheNameOfAMemberDoesNotMakeItUsedWithoutALookup() throws Exception {
        assertEquals(List.of(
                "1:16-21 Variable title is never read",
                "2:17-22 close is never used"), warnings("""
                class A {
                    private int title;
                    private void close() {
                    }
                    String names() {
                        return "title" + "close";
                    }
                }
                """));
    }

    @Test
    public void aLookupByANameThatIsNotALiteralKeepsWhatAnyTextOfTheSourceNames() throws Exception {
        assertEquals(List.of("5:17-22 other is never used"), warnings("""
                import java.lang.invoke.MethodHandles;
                import java.lang.invoke.MethodType;
                class A {
                    private void found() {
                    }
                    private void other() {
                    }
                    Object find(boolean first) throws Exception {
                        String name = first ? "found" : "missing";
                        return MethodHandles.lookup().findVirtual(A.class, name, MethodType.methodType(void.class));
                    }
                }
                """));
    }

    @Test
    public void whatIsSuppressedOrInjectedFromFxmlIsNotToldOf() throws Exception {
        assertEquals(List.of("14:16-21 Variable plain is never read"), warnings("""
                import javafx.fxml.FXML;
                class Controller {
                    @FXML
                    private Object button;
                    @FXML
                    private void onAction() {
                    }
                    @SuppressWarnings("unused")
                    private int kept;
                    @SuppressWarnings({"rawtypes", "unused"})
                    void m() {
                        int local = 1;
                    }
                    @SuppressWarnings("rawtypes")
                    private int plain;
                }
                @SuppressWarnings("unused")
                class Quiet {
                    private int field;
                    private void method() {
                    }
                }
                """, """
                package javafx.fxml;
                public @interface FXML {
                }
                """));
    }

    @Test
    public void theLineBeingTypedInIsLeftAlone() throws Exception {
        String source = """
                class A {
                    void m() {
                        int first = 1;
                        int second = 2;
                    }
                }
                """;
        assertEquals(List.of("2:12-17 Variable first is never read", "3:12-18 Variable second is never read"),
                warnings(source, -1));
        assertEquals(List.of("2:12-17 Variable first is never read"), warnings(source, 3));
    }

    @Test
    public void aSourceWithErrorsIsStillLookedAt() throws Exception {
        // As in NetBeans: the name that is misspelt is an error of javac, and the variable it was meant for is unused.
        assertEquals(List.of("2:15-20 Variable scene is never read"), warnings("""
                class A {
                    void m(StringBuilder stage) {
                        String scene = "s";
                        stage.append(scenex);
                    }
                }
                """));
    }

    @Test
    public void aNameIsFoundAsAWholeWordAndNotInAComment() {
        String text = "int /* x */ xx = 1, // x\n x = 2;";
        assertEquals(26, JavaUnusedAnalyzer.findWord(text, "x", 0, text.length()));
        assertEquals(12, JavaUnusedAnalyzer.findWord(text, "xx", 0, text.length()));
        assertEquals(-1, JavaUnusedAnalyzer.findWord(text, "x", 0, 20));
        assertEquals(-1, JavaUnusedAnalyzer.findWord(text, "y", 0, text.length()));
        assertEquals(0, JavaUnusedAnalyzer.findWord("name", "name", 0, 4));
        assertEquals(-1, JavaUnusedAnalyzer.findWord("name", "name", 0, 3));
    }

    // --- Helpers ---------------------------------------------------------------------------------

    private static List<String> warnings(String source, String... others) throws Exception {
        return warnings(source, -1, others);
    }

    /**
     * The warnings of {@code source}, compiled with {@code others}, each as
     * {@code line:from-to message}, in the order of the text.
     */
    private static List<String> warnings(String source, int editLine, String... others) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        List<JavaFileObject> files = new ArrayList<>();
        files.add(file("Source0.java", source));
        for (int i = 0; i < others.length; i++) {
            files.add(file("Other" + i + ".java", others[i]));
        }
        // The errors of a source are for javac to tell: here they are let go.
        JavacTask task = (JavacTask) compiler.getTask(null, null, _ -> { }, List.of("-proc:none"), null, files);
        CompilationUnitTree unit = task.parse().iterator().next();
        task.analyze();
        List<String> told = new ArrayList<>();
        for (TextPosResult result : JavaUnusedAnalyzer.analyze(unit, Trees.instance(task), task.getElements(),
                task.getTypes(), source, SourceUtils.computeLineStarts(source), editLine)) {
            assertEquals(TokenCategory.WARNING.style(), result.style());
            assertEquals(result.start().index(), result.end().index());
            assertTrue(result.end().offset() > result.start().offset());
            told.add(result.start().index() + ":" + result.start().offset() + "-" + result.end().offset()
                    + " " + result.message());
        }
        return told;
    }

    private static JavaFileObject file(String name, String text) {
        return new SimpleJavaFileObject(URI.create("string:///" + name), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return text;
            }
        };
    }
}
