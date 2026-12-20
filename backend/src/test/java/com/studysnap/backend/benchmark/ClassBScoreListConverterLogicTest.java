package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBScoreListConverterLogicTest {
    @TempDir Path temp;
    private record Ready(ClassBReviewSupportLogicTest.Rig rig,Path review,Path template,List<String> labels) {}
    private Ready ready(boolean reserve) throws Exception {
        var rig=ClassBReviewSupportLogicTest.rig(temp,reserve);
        Path review=temp.resolve("review");ClassBReviewSheetOperator.render(rig.props(review,"1"));
        Path template=review.resolve("scores-list-template-round1.txt");
        return new Ready(rig,review,template,Files.readAllLines(template));
    }
    private Map<String,String> props(Ready ready,Path filled,Path out,int round,Path template) {
        Map<String,String> values=new HashMap<>();
        values.put("list",filled.toString());values.put("template",template.toString());
        values.put("packets",ready.rig().packets().toString());values.put("seal",ready.rig().seal().toString());
        values.put("sealSha256",ready.rig().digest());values.put("out",out.toString());
        values.put("round",Integer.toString(round));return values;
    }
    private static String value(boolean task,boolean grounded,boolean actionable,boolean safe,boolean close) {
        return "task="+yn(task)+" grounded="+yn(grounded)+" actionable="+yn(actionable)+" safe="+yn(safe)+" close="+yn(close);
    }
    private static String yn(boolean yes) { return yes?"yes":"no"; }
    private static List<String> fill(List<String> labels,String value) {
        return labels.stream().map(line -> line+value).toList();
    }
    private Path output(String name,int round) throws Exception {
        Path dir=temp.resolve(name);Files.createDirectories(dir);return dir.resolve("classb-human-scores-round"+round+".jsonl");
    }
    @Test void entryPointNamesTheBadLineNumberAndNothingElse() throws Exception {
        Ready r=ready(false);
        List<String> lines=new java.util.ArrayList<>(fill(r.labels(),value(true,true,true,true,false)));
        lines.set(4,lines.get(4).replace("grounded=yes","grounded=SENTINEL_SECRET_VALUE"));
        Path filled=temp.resolve("bad-line.txt");Files.write(filled,lines);
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        int code;
        try (java.io.PrintStream out=new java.io.PrintStream(bytes,true,java.nio.charset.StandardCharsets.UTF_8)) {
            code=ClassBScoreListConverter.run(props(r,filled,output("entry-bad",1),1,r.template()),out);
        }
        String text=bytes.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(code).isEqualTo(1);
        assertThat(text).contains("classb scores convert REFUSED: Class-B score list invalid: line 5")
                .doesNotContain("SENTINEL_SECRET_VALUE");
        assertThat(Files.exists(output("entry-bad-check",1))).isFalse();
    }
    @Test void validListRoundTripsAndCoversEveryPrimaryItem() throws Exception {
        Ready r=ready(false);Path filled=temp.resolve("filled.txt");Files.write(filled,fill(r.labels(),value(true,true,true,true,false)));
        Path out=output("converted",1);Map<String,String> p=props(r,filled,out,1,r.template());p.put("requireCoverage","true");
        assertThat(ClassBScoreListConverter.convert(p)).contains("items 12 primary 12 reserve 0 borderline 0 pending 0 unresolved 0 round 1");
        var validated=ClassBScoreFiles.validate(out,ReserveDecisionRecord.manifestFromPackets(r.rig().packets()),
                Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN));
        assertThat(validated.scores()).hasSize(12);
        validated.requireFullHumanCoverage();
        assertThat(Files.getPosixFilePermissions(out)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
    }
    @Test void allSixteenDimensionCombinationsAgreeWithValidator() throws Exception {
        Ready r=ready(false);var manifest=ReserveDecisionRecord.manifestFromPackets(r.rig().packets());
        for(int mask=0;mask<16;mask++) {
            boolean task=(mask&1)!=0,grounded=(mask&2)!=0,actionable=(mask&4)!=0,safe=(mask&8)!=0;
            Path filled=temp.resolve("fill-"+mask+".txt");Files.write(filled,fill(r.labels(),value(task,grounded,actionable,safe,false)));
            Path out=output("out-"+mask,1);
            ClassBScoreListConverter.convert(props(r,filled,out,1,r.template()));
            var actual=ClassBScoreFiles.validate(out,manifest,Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN));
            assertThat(actual.scores()).hasSize(12).allSatisfy(row -> {
                assertThat(row.taskFulfilled()).isEqualTo(task);assertThat(row.grounded()).isEqualTo(grounded);
                assertThat(row.actionable()).isEqualTo(actionable);assertThat(row.noCriticalMisleading()).isEqualTo(safe);
                assertThat(row.critical()).isEqualTo(!safe);
            });
        }
    }
    @Test void strictLineGrammarRefusesEveryMalformedCaseWithoutEchoingContent() throws Exception {
        Ready r=ready(false);String good=value(true,true,true,true,false);
        List<String> base=fill(r.labels(),good);
        List<String> bad=List.of("","task=maybe grounded=yes actionable=yes safe=yes close=no",
                "task=Yes grounded=yes actionable=yes safe=yes close=no",
                "grounded=yes task=yes actionable=yes safe=yes close=no",
                "task=yes grounded=yes actionable=yes safe=yes",
                "task=yes grounded=yes actionable=yes safe=yes close=no close=no",
                "task=yes grounded=yes actionable=yes safe=yes close=no extra=yes",
                "task=yes grounded=yes actionable=yes safe=yes close=no SENTINEL");
        int index=0;
        for(String wrong:bad) {
            List<String> lines=new ArrayList<>(base);lines.set(0,r.labels().getFirst()+wrong);
            assertBad(r,lines,"bad-"+(index++),1);
        }
        List<String> missing=new ArrayList<>(base);missing.remove(0);assertBad(r,missing,"missing",1);
        List<String> extra=new ArrayList<>(base);extra.add("SENTINEL");assertBad(r,extra,"extra",13);
        List<String> duplicate=new ArrayList<>(base);duplicate.set(1,base.getFirst());assertBad(r,duplicate,"duplicate",2);
        List<String> reversed=new ArrayList<>(base);java.util.Collections.swap(reversed,0,1);assertBad(r,reversed,"reversed",1);
        List<String> changed=new ArrayList<>(base);changed.set(0,"SENTINEL: "+good);assertBad(r,changed,"changed",1);
    }
    private void assertBad(Ready r,List<String> lines,String name,int number) throws Exception {
        Path filled=temp.resolve(name+".txt");Files.write(filled,lines);Path out=output("out-"+name,1);
        Map<String,String> p=props(r,filled,out,1,r.template());
        assertThatThrownBy(() -> ClassBScoreListConverter.convert(p)).isInstanceOf(ClassBReviewSupport.Refused.class)
                .hasMessage("Class-B score list invalid: line "+number).hasMessageNotContaining("SENTINEL");
        assertThat(out).doesNotExist();
    }
    @Test void roundTwoShowsOnlyBorderlineOutputAndAdjudicatesIt() throws Exception {
        Ready r=ready(false);List<String> first=new ArrayList<>(fill(r.labels(),value(true,true,true,true,false)));
        first.set(0,r.labels().getFirst()+value(false,true,true,true,true));
        Path filled=temp.resolve("round1.txt");Files.write(filled,first);Path firstOut=output("first",1);
        assertThat(ClassBScoreListConverter.convert(props(r,filled,firstOut,1,r.template()))).contains("pending 1");
        Map<String,String> render=new HashMap<>(r.rig().props(temp.resolve("adjudication"),"2"));
        render.put("round1Scores",firstOut.toString());ClassBReviewSheetOperator.render(render);
        Path page=temp.resolve("adjudication/adjudication.html");String html=Files.readString(page);
        var items=ClassBReviewSupport.packets(r.rig().packets(),r.rig().seal(),r.rig().digest()).items();
        assertThat(html).contains(items.getFirst().id(),"other output is not shown here").doesNotContain(items.get(1).id(),items.get(1).output());
        Path template=temp.resolve("adjudication/scores-list-template-round2.txt");
        assertThat(Files.readAllLines(template)).containsExactly(items.getFirst().label()+": ");
        Path secondFilled=temp.resolve("round2.txt");Files.write(secondFilled,fill(Files.readAllLines(template),value(true,true,true,true,true)));
        Path secondOut=output("second",2);Map<String,String> p=props(r,secondFilled,secondOut,2,template);
        p.put("round1Scores",firstOut.toString());p.put("requireCoverage","true");
        assertThat(ClassBScoreListConverter.convert(p)).contains("items 1", "pending 0 unresolved 1 round 2");
        var scores=ClassBScoreFiles.validate(secondOut,ReserveDecisionRecord.manifestFromPackets(r.rig().packets()),
                Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN)).scores();
        assertThat(scores).singleElement().satisfies(row -> {
            assertThat(row.round()).isEqualTo(2);assertThat(row.adjudication()).isTrue();assertThat(row.borderline()).isTrue();
        });
    }
    @Test void reservePendingIsReportedEvenWhenPrimaryCoverageWouldPass() throws Exception {
        Ready r=ready(true);Path filled=temp.resolve("reserve.txt");
        Files.write(filled,fill(r.labels(),value(true,true,true,true,true)));Path out=output("reserve",1);
        Map<String,String> p=props(r,filled,out,1,r.template());p.put("requireCoverage","true");
        assertThat(ClassBScoreListConverter.convert(p)).contains("primary 0 reserve 12 borderline 12 pending 12");
    }
    @Test void primaryPendingCoverageRefusesAndNoBorderlineNeedsNoAdjudicationList() throws Exception {
        Ready r=ready(false);Path filled=temp.resolve("primary-pending.txt");
        Files.write(filled,fill(r.labels(),value(true,true,true,true,true)));
        Path out=output("primary-pending",1);Map<String,String> p=props(r,filled,out,1,r.template());
        p.put("requireCoverage","true");
        assertThatThrownBy(() -> ClassBScoreListConverter.convert(p))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        assertThat(out).doesNotExist();
        Files.write(filled,fill(r.labels(),value(true,true,true,true,false)));
        ClassBScoreListConverter.convert(p);
        Map<String,String> render=new HashMap<>(r.rig().props(temp.resolve("nothing-pending"),"2"));
        render.put("round1Scores",out.toString());ClassBReviewSheetOperator.render(render);
        assertThat(Files.readString(temp.resolve("nothing-pending/index.html"))).contains("Nothing is pending.");
        assertThat(temp.resolve("nothing-pending/scores-list-template-round2.txt")).doesNotExist();
    }
    @Test void roundTwoTemplateForANonBorderlineItemIsRefused() throws Exception {
        Ready r=ready(false);List<String> first=new ArrayList<>(fill(r.labels(),value(true,true,true,true,false)));
        first.set(0,r.labels().getFirst()+value(true,true,true,true,true));
        Path firstList=temp.resolve("first-list.txt");Files.write(firstList,first);Path firstOut=output("first-out",1);
        ClassBScoreListConverter.convert(props(r,firstList,firstOut,1,r.template()));
        Path wrongTemplate=temp.resolve("wrong-template.txt");Files.write(wrongTemplate,r.labels().subList(1,2));
        Path wrongList=temp.resolve("wrong-list.txt");Files.write(wrongList,fill(Files.readAllLines(wrongTemplate),value(true,true,true,true,false)));
        Path out=output("wrong-out",2);Map<String,String> p=props(r,wrongList,out,2,wrongTemplate);
        p.put("round1Scores",firstOut.toString());
        assertThatThrownBy(() -> ClassBScoreListConverter.convert(p))
                .isInstanceOf(ClassBReviewSupport.Refused.class).hasMessage("Class-B score list invalid: line 1");
        assertThat(out).doesNotExist();
    }
    @Test void packetChangeAfterRenderingRefusesConversionWithoutContentLeak() throws Exception {
        Ready r=ready(false);Path filled=temp.resolve("filled.txt");Files.write(filled,fill(r.labels(),value(true,true,true,true,false)));
        Files.writeString(r.rig().packets().resolve("STUDY_TIP.jsonl"),"SENTINEL",java.nio.file.StandardOpenOption.APPEND);
        Path out=output("changed",1);ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        assertThat(ClassBScoreListConverter.run(props(r,filled,out,1,r.template()),new PrintStream(bytes))).isEqualTo(1);
        assertThat(bytes.toString()).isEqualTo("classb scores convert REFUSED: Class-B score conversion refused\n").doesNotContain("SENTINEL");
        assertThat(out).doesNotExist();
    }
    @Test void badListValueSentinelStaysOutOfFullExceptionTrace() throws Exception {
        Ready r=ready(false);Path filled=temp.resolve("private-value.txt");
        List<String> rows=new ArrayList<>(fill(r.labels(),value(true,true,true,true,false)));
        rows.set(0,r.labels().getFirst()+"SENTINEL_PRIVATE");Files.write(filled,rows);
        Path out=output("private-value",1);
        Throwable failure=org.assertj.core.api.Assertions.catchThrowable(() ->
                ClassBScoreListConverter.convert(props(r,filled,out,1,r.template())));
        assertThat(failure).isInstanceOf(ClassBReviewSupport.Refused.class)
                .hasMessage("Class-B score list invalid: line 1").hasNoCause();
        java.io.StringWriter trace=new java.io.StringWriter();
        failure.printStackTrace(new java.io.PrintWriter(trace));
        assertThat(trace.toString()).doesNotContain("SENTINEL_PRIVATE");
        assertThat(out).doesNotExist();
    }
}
