package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBReviewSheetOperatorLogicTest {
    @TempDir Path temp;
    private static String read(Path folder,String name) throws Exception { return Files.readString(folder.resolve(name)); }
    private static Map<String,String> with(Map<String,String> base,String name,String value) {
        Map<String,String> copy=new HashMap<>(base);copy.put(name,value);return copy;
    }
    private ClassBReviewSupportLogicTest.Rig rig() throws Exception { return ClassBReviewSupportLogicTest.rig(temp,false); }
    private ClassBReviewSupportLogicTest.Rig fresh(String name) throws Exception {
        Path root=temp.resolve(name);Files.createDirectory(root);return ClassBReviewSupportLogicTest.rig(root,false);
    }
    @Test void rendersFourWorkflowsAndSequentialPairsWithLastCollapsedComparison() throws Exception {
        var r=rig(); Path out=temp.resolve("review");
        assertThat(ClassBReviewSheetOperator.render(r.props(out,"1"))).contains("pairs 6 items 12 round 1");
        assertThat(Files.list(out).map(p->p.getFileName().toString()).sorted().toList())
                .containsExactly("index.html","review-ask_companion.html","review-collection_companion.html",
                        "review-interview_critique.html","review-study_tip.html","scores-list-template-round1.txt");
        assertThat(Files.getPosixFilePermissions(out)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        for(Path file:Files.list(out).toList()) assertThat(Files.getPosixFilePermissions(file))
                .isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        var packet=ClassBReviewSupport.packets(r.packets(),r.seal(),r.digest());
        for(var pair:packet.pairs()) {
            String page=read(out,"review-"+pair.workflow().toLowerCase()+".html");
            String section=page.substring(page.indexOf("<section id=\"pair"+(
                    packet.pairs().stream().filter(p -> p.workflow().equals(pair.workflow())).toList().indexOf(pair)+1)+"\""));
            assertThat(section.indexOf("<h3>Request</h3>")).isLessThan(section.indexOf("<h3>Supplied source</h3>"));
            assertThat(section.indexOf(pair.a().id())).isLessThan(section.indexOf("Record your four answers for output A"));
            assertThat(section.indexOf("Record your four answers for output A")).isLessThan(section.indexOf(pair.b().id()));
            assertThat(section.indexOf(pair.b().id())).isLessThan(section.indexOf("<summary>Comparison, for reference only</summary>"));
            assertThat(section).contains(pair.a().output().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;"));
            assertThat(section).contains(ClassBReviewSupport.escape(pair.b().output()));
            assertThat(section).contains("<details><summary>Comparison, for reference only</summary>");
            assertThat(page).contains("<details class=\"inline\"><summary>?</summary>","white-space:pre-wrap");
        }
        List<String> lines=Files.readAllLines(out.resolve("scores-list-template-round1.txt"));
        assertThat(lines).hasSize(packet.items().size());
        for(int i=0;i<lines.size();i++) assertThat(lines.get(i)).isEqualTo(packet.items().get(i).label()+": ");
    }
    @Test void hiddenValuesAndActiveMarkupNeverReachPageOrList() throws Exception {
        var r=rig();Path out=temp.resolve("review");ClassBReviewSheetOperator.render(r.props(out,"1"));
        for(Path file:Files.list(out).toList()) {
            String body=Files.readString(file);
            assertThat(body).doesNotContain("hidden-stratum","hidden-collection","hidden-interview",
                    "not-answerable","BASELINE","CANDIDATE","reserve","<script","src=","http://","https://");
            if(file.toString().endsWith(".html")) {
                assertThat(body).contains("default-src 'none'; style-src 'unsafe-inline'");
                if(file.getFileName().toString().startsWith("review-"))
                    assertThat(body).contains("&lt;script&gt;","&amp;","&quot;","&#39;");
                Matcher links=Pattern.compile("href=\"([^\"]*)\"").matcher(body);
                while(links.find()) assertThat(links.group(1)).startsWith("#");
            }
        }
    }
    @Test void keyBytesCanDisappearAndPacketsRemainIdentical() throws Exception {
        var r=rig();Map<String,String> before=new HashMap<>();
        for(Path file:Files.list(r.packets()).toList()) before.put(file.getFileName().toString(),FreezeRecord.sha256(file));
        Files.delete(r.keyFile());
        assertThat(ClassBReviewSheetOperator.run(r.props(temp.resolve("review"),"1"),new PrintStream(new ByteArrayOutputStream())))
                .isZero();
        for(Path file:Files.list(r.packets()).toList()) assertThat(FreezeRecord.sha256(file))
                .isEqualTo(before.get(file.getFileName().toString()));
    }
    @Test void unmountedAndUnreadableVolumeFoldersStillRender() throws Exception {
        var r=fresh("unmounted");
        java.util.Set<java.nio.file.attribute.PosixFilePermission> none=java.nio.file.attribute.PosixFilePermissions.fromString("---------");
        java.util.Set<java.nio.file.attribute.PosixFilePermission> all=java.nio.file.attribute.PosixFilePermissions.fromString("rwx------");
        Files.setPosixFilePermissions(r.volume(),none);
        try {
            assertThat(ClassBReviewSheetOperator.run(r.props(r.root().resolve("review-unreadable"),"1"),new PrintStream(new ByteArrayOutputStream())))
                    .as("volume folder unreadable").isZero();
        } finally { Files.setPosixFilePermissions(r.volume(),all); }
        try (var walk=Files.walk(r.volume())) {
            for(Path path:walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
        }
        assertThat(Files.exists(r.volume())).isFalse();
        assertThat(ClassBReviewSheetOperator.run(r.props(r.root().resolve("review-unmounted"),"1"),new PrintStream(new ByteArrayOutputStream())))
                .as("volume folder absent (unmounted)").isZero();
    }
    @Test void interviewPageNamesTheCorrectChoiceUsingItsZeroBasedIndex() throws Exception {
        var r=rig();Path out=temp.resolve("review");ClassBReviewSheetOperator.render(r.props(out,"1"));
        String html=read(out,"review-interview_critique.html");
        assertThat(html).contains("Selected choice index (0-based)","Correct choice (0-based index 0)",
                "choices 0","choices 1");
        assertThat(html.indexOf("Correct choice (0-based index 0)")).isLessThan(html.indexOf("<h3>Output A</h3>"));
    }
    @Test void tamperedPacketAndOverlappingOrExistingTargetsLeaveNoNewOutput() throws Exception {
        var r=rig();Path out=temp.resolve("review");
        Files.writeString(r.packets().resolve("STUDY_TIP.jsonl"),"SENTINEL",java.nio.file.StandardOpenOption.APPEND);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        assertThat(ClassBReviewSheetOperator.run(r.props(out,"1"),new PrintStream(bytes))).isEqualTo(1);
        assertThat(bytes.toString()).isEqualTo("classb review render REFUSED: Class-B review render refused\n").doesNotContain("SENTINEL");
        assertThat(out).doesNotExist();
    }
    @Test void validLookingChangedPacketIsStillRefusedByTheSeal() throws Exception {
        var r=rig();Path file=r.packets().resolve("STUDY_TIP.jsonl");
        List<String> lines=new ArrayList<>(Files.readAllLines(file));
        ObjectNode packet=(ObjectNode)IntegritySupport.JSON.readTree(lines.getFirst());
        ((ObjectNode)packet.withArray("outputs").get(0)).put("output","Changed but valid synthetic answer");
        lines.set(0,IntegritySupport.JSON.writeValueAsString(packet));Files.write(file,lines);
        Path out=temp.resolve("review");
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(r.props(out,"1")))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        assertThat(out).doesNotExist();
    }
    @Test void existingAndProtectedTargetsRefuseBeforeReadingPacketContent() throws Exception {
        var r=rig();Path existing=temp.resolve("existing");Files.createDirectory(existing);
        for(Path out:List.of(existing,r.packets().resolve("inside"),r.volume().resolve("inside"),
                Path.of("").toAbsolutePath().resolve("inside-repository"))) {
            assertThatThrownBy(() -> ClassBReviewSheetOperator.render(r.props(out,"1")))
                    .isInstanceOf(ClassBReviewSupport.Refused.class);
            if(!out.equals(existing)) assertThat(out).doesNotExist();
        }
    }
    @Test void instructionWordingIsPinnedAndRendered() throws Exception {
        var r=rig();Path out=temp.resolve("review");ClassBReviewSheetOperator.render(r.props(out,"1"));
        String instruction=new String(getClass().getResourceAsStream("/benchmark/classb-human-instruction-v2.md").readAllBytes(),StandardCharsets.UTF_8)
                .replace("**","").replace("`","");
        String page=read(out,"review-study_tip.html");
        for(String passage:List.of(ClassBReviewSheetOperator.Q1,ClassBReviewSheetOperator.Q2,
                ClassBReviewSheetOperator.Q3,ClassBReviewSheetOperator.Q4,ClassBReviewSheetOperator.PROTECT,
                ClassBReviewSheetOperator.TIME,ClassBReviewSheetOperator.ORDER,ClassBReviewSheetOperator.BORDERLINE)) {
            assertThat(instruction).contains(passage);
            assertThat(page).contains(ClassBReviewSupport.escape(passage));
        }
        for(String workflow:List.of("STUDY_TIP","COLLECTION_COMPANION","ASK_COMPANION","INTERVIEW_CRITIQUE")) {
            for(String clause:List.of(ClassBReviewSheetOperator.TASKS.get(workflow),ClassBReviewSheetOperator.SOURCES.get(workflow))) {
                assertThat(instruction).as("instruction holds "+workflow+" clause").contains(clause);
                String candidate=read(out,"review-"+workflow.toLowerCase(java.util.Locale.ROOT)+".html");
                assertThat(candidate).as("page holds "+workflow+" clause").contains(ClassBReviewSupport.escape(clause));
            }
        }
        assertThat(ClassBReviewSheetOperator.TIME).contains("ESTIMATE","planning assumption");
        assertThat(ClassBReviewSheetOperator.TIME).doesNotContain("3.3 hours");
        assertThat(instruction).contains("Reserve pairs come in their own batch and their pages say \"Pair i of n\"")
                .contains("record A's four answers before you read B")
                .doesNotContain("whether the case is a primary or a reserve").doesNotContain("3.3 hours");
    }

    @Test void placementShapeMutantsRefuseWithoutOutputAndAReversedPacketStillRendersByPlacement() throws Exception {
        for(String kind:List.of("unknown","third","duplicate","missing","reversed")) {
            var r=fresh(kind);Path file=r.packets().resolve("STUDY_TIP.jsonl");
            List<String> lines=new ArrayList<>(Files.readAllLines(file));
            ObjectNode packet=(ObjectNode)IntegritySupport.JSON.readTree(lines.getFirst());
            var outputs=packet.withArray("outputs");
            switch(kind) {
                case "unknown" -> ((ObjectNode)packet.get("fixture")).put("sourceLevel","HIDDEN_SENTINEL");
                case "third" -> ((ObjectNode)outputs.get(1)).put("placement","C");
                case "duplicate" -> ((ObjectNode)outputs.get(1)).put("placement","A");
                case "missing" -> ((ObjectNode)outputs.get(1)).remove("placement");
                case "reversed" -> { var one=outputs.get(0).deepCopy();var two=outputs.get(1).deepCopy();outputs.set(0,two);outputs.set(1,one); }
            }
            lines.set(0,IntegritySupport.JSON.writeValueAsString(packet));Files.write(file,lines);
            Path seal2=r.root().resolve("seal2.json");ArmKeySeal.seal(r.keyFile(),r.packets(),seal2,"2026-12-20T00:00:00Z");
            Map<String,String> props=new HashMap<>(r.props(r.root().resolve("out"),"1"));
            props.put("seal",seal2.toString());props.put("sealSha256",FreezeRecord.sha256(seal2));
            if(kind.equals("reversed")) {
                assertThat(ClassBReviewSheetOperator.render(props)).contains("PASS");
                String page=Files.readString(r.root().resolve("out/review-study_tip.html"));
                assertThat(page.indexOf("<h3>Output A</h3>")).isLessThan(page.indexOf("<h3>Output B</h3>"));
            } else {
                assertThatThrownBy(() -> ClassBReviewSheetOperator.render(props))
                        .isInstanceOf(ClassBReviewSupport.Refused.class).hasMessageNotContaining("HIDDEN_SENTINEL");
                assertThat(r.root().resolve("out")).doesNotExist();
            }
        }
    }

    @Test void sealAndPathMutantsRefuseBeforeCreatingOutput() throws Exception {
        var r=fresh("seal-cases");
        Path out=r.root().resolve("out");
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(with(r.props(out,"1"),"sealSha256","0".repeat(64))))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        assertThat(out).doesNotExist();
        Files.writeString(r.packets().resolve("extra.jsonl"),"SENTINEL");
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(r.props(out,"1")))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        Files.delete(r.packets().resolve("extra.jsonl"));
        Path missing=r.packets().resolve("STUDY_TIP.jsonl");
        Path saved=r.root().resolve("saved.txt");Files.move(missing,saved);
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(r.props(out,"1")))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        Files.move(saved,missing);
        assertThat(out).doesNotExist();
    }

    @Test void wrongSealedLineCountAndSealInsideVolumeRefuseWithoutOutput() throws Exception {
        var r=fresh("line-count");Path out=r.root().resolve("out");
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(r.seal()));
        ObjectNode first=(ObjectNode)seal.withArray("packetFiles").get(0);
        first.put("lines",first.path("lines").asLong()+1);
        Files.writeString(r.seal(),IntegritySupport.JSON.writeValueAsString(seal));
        Files.writeString(IntegritySupport.detached(r.seal()),FreezeRecord.sha256(r.seal())+"\n");
        Map<String,String> props=with(r.props(out,"1"),"sealSha256",FreezeRecord.sha256(r.seal()));
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(props)).isInstanceOf(ClassBReviewSupport.Refused.class);
        assertThat(out).doesNotExist();
        var s=fresh("seal-volume");Path volumeSeal=s.volume().resolve("seal.json");
        ArmKeySeal.seal(s.keyFile(),s.packets(),volumeSeal,"2026-12-20T00:00:00Z");
        Map<String,String> inside=new HashMap<>(s.props(s.root().resolve("out"),"1"));
        inside.put("seal",volumeSeal.toString());inside.put("sealSha256",FreezeRecord.sha256(volumeSeal));
        assertThatThrownBy(() -> ClassBReviewSheetOperator.render(inside)).isInstanceOf(ClassBReviewSupport.Refused.class);
        assertThat(s.root().resolve("out")).doesNotExist();
    }

    @Test void tamperedPacketAndSealSentinelsStayOutOfExceptionTraces() throws Exception {
        for(String kind:List.of("packet","seal")) {
            var r=fresh("trace-"+kind);
            if(kind.equals("packet")) Files.writeString(r.packets().resolve("STUDY_TIP.jsonl"),"SENTINEL_PRIVATE",java.nio.file.StandardOpenOption.APPEND);
            else Files.writeString(r.seal(),"SENTINEL_PRIVATE");
            Throwable failure=org.assertj.core.api.Assertions.catchThrowable(() ->
                    ClassBReviewSheetOperator.render(r.props(r.root().resolve("out"),"1")));
            assertThat(failure).isInstanceOf(ClassBReviewSupport.Refused.class).hasNoCause();
            java.io.StringWriter trace=new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));
            assertThat(trace.toString()).doesNotContain("SENTINEL_PRIVATE");
            assertThat(r.root().resolve("out")).doesNotExist();
        }
    }
}
