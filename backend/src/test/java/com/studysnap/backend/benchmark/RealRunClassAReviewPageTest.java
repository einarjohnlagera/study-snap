package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic dump and actual V2 loader exercises; no scorer process is launched. */
class RealRunClassAReviewPageTest {
    @TempDir Path temp;

    private Map<String,String> inputs() throws Exception {
        Path dump=RealRunClassAFixtures.dump();
        Path draw=temp.resolve("draw.jsonl");
        ObjectNode entry=IntegritySupport.JSON.createObjectNode();
        entry.put("workflow",RealRunClassAFixtures.STEM).put("purpose",SeedStreamRegistry.SPOT_CHECK)
                .put("round",1).put("frameSha256","a".repeat(64)).put("frameSize",1)
                .put("count",1).put("exhausted",false).put("registrySha256","b".repeat(64))
                .put("clockUtc",RealRunClassAFixtures.CLOCK);
        entry.putArray("selectedPairIds").add("NOTE_ADAPTIVE#1");
        new DrawLog(draw).append(entry);
        Path instruction=StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("docs/claude-plans/2026-12-21-real-run-drivers/real-run-classa-human-instruction.md");
        Map<String,String> props=new HashMap<>();
        props.put("packets",dump.resolve("packets").toString());
        props.put("seal",dump.resolve("seal.json").toString());
        props.put("sealSha256",FreezeRecord.sha256(dump.resolve("seal.json")));
        props.put("draw",draw.toString());
        props.put("p",RealRunClassAFixtures.scores(temp,"P").toString());
        props.put("s",RealRunClassAFixtures.scores(temp,"S").toString());
        props.put("mapping",RealRunClassAFixtures.mapping().toString());
        props.put("registry",RealRunClassAFixtures.registry(temp).toString());
        props.put("instruction",instruction.toString());
        props.put("out",temp.resolve("review").toString());
        return props;
    }
    private static ObjectNode cleanValue() {
        ObjectNode row=IntegritySupport.JSON.createObjectNode();
        row.put("verdict","CLEAN").putNull("criticalType");
        row.putArray("defensibleChoiceIds").add(0);
        row.putNull("answerCount").putNull("keyDefensible");
        row.put("minorWording",false).put("borderline",false)
                .putNull("rationale").putNull("rationaleQuote")
                .putNull("rootCause").putNull("inputSpanQuote");
        return row;
    }
    private Path filled(Map<String,String> props,ObjectNode first,ObjectNode second) throws Exception {
        List<String> lines=Files.readAllLines(Path.of(props.get("template")));
        Path file=temp.resolve("filled-"+Files.list(temp).count()+".txt");
        Files.writeString(file,lines.get(0).replace("{}",first.toString())+"\n"
                +lines.get(1).replace("{}",second.toString())+"\n");
        props.put("list",file.toString());
        return file;
    }
    private Map<String,String> ready() throws Exception {
        Map<String,String> props=inputs();
        RealRunClassAReviewSheetOperator.render(props);
        props.put("template",Path.of(props.get("out")).resolve("scores-list-template.txt").toString());
        props.put("out",temp.resolve("H.jsonl").toString());
        filled(props,cleanValue(),cleanValue());
        return props;
    }

    @Test void pageShowsOnlyDrawnPairAndBothVerdictsWithInstructionDigest() throws Exception {
        Map<String,String> props=inputs();
        var s=RealRunClassAFixtures.clean("blind-00001","S");
        s.put("ambiguityClass","MINOR_WORDING").put("borderline",true)
                .put("rationale","The question wording could be tighter.")
                .put("rationaleQuote","Which boundary?").put("rootCause","GENERATOR");
        Files.writeString(Path.of(props.get("s")),s+"\n"+RealRunClassAFixtures.clean("blind-00002","S")+"\n");
        String status=RealRunClassAReviewSheetOperator.render(props);
        String page=Files.readString(Path.of(props.get("out")).resolve("review.html"));
        assertTrue(status.contains("pairs 1 items 2"));
        assertTrue(status.contains(FreezeRecord.sha256(Path.of(props.get("instruction")))));
        assertTrue(page.contains("Output A") && page.contains("Output B"));
        assertTrue(page.contains("blind-00001") && page.contains("blind-00002"));
        assertTrue(page.contains("P verdict: CLEAN"));
        assertTrue(page.contains("S verdict: QUALITY_FAIL"));
        assertTrue(page.contains("Which boundary?"));
        ArmKeySeal.Seal seal=ArmKeySeal.load(Path.of(props.get("seal")));
        for(String token:List.of("BASELINE","LUNA","gpt-6-sol","claude-opus-5-5","stratum",
                "sourceLevel","fixtureId",seal.armKeyFileName(),seal.armKeySha256(),
                props.get("packets"),props.get("draw"),"synthetic-seed-123456789"))
            assertFalse(page.contains(token),token);
        assertTrue(page.contains("Instruction SHA-256"));
    }

    @Test void pageShowsWorkingSolutionEscapedWithDoNotQuoteLabel() throws Exception {
        Map<String,String> props=inputs();
        Path copy=temp.resolve("solution-dump"); Files.createDirectory(copy);
        Path packets=copy.resolve("packets"); Files.createDirectory(packets);
        ObjectNode line=(ObjectNode)IntegritySupport.JSON.readTree(
                Files.readString(Path.of(props.get("packets")).resolve("NOTE_ADAPTIVE.jsonl")).strip());
        ((ObjectNode)line.path("outputs").get(0).path("items").get(0).path("question"))
                .put("workingSolution","Step <one> of the solution");
        ((ObjectNode)line.path("outputs").get(1).path("items").get(0).path("question"))
                .put("workingSolution","  ");
        Path packet=packets.resolve("NOTE_ADAPTIVE.jsonl");
        Files.writeString(packet,line+"\n");
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(Path.of(props.get("seal"))));
        ((ObjectNode)seal.path("packetFiles").get(0)).put("sha256",FreezeRecord.sha256(packet));
        Path sealFile=copy.resolve("seal.json"); Files.writeString(sealFile,seal.toString());
        Files.writeString(copy.resolve("seal.json.sha256"),FreezeRecord.sha256(sealFile)+"\n");
        props.put("packets",packets.toString()); props.put("seal",sealFile.toString());
        props.put("sealSha256",FreezeRecord.sha256(sealFile));
        RealRunClassAReviewSheetOperator.render(props);
        String page=Files.readString(Path.of(props.get("out")).resolve("review.html"));
        assertTrue(page.contains("Step &lt;one&gt; of the solution"));
        assertFalse(page.contains("Step <one>"));
        assertEquals(1,page.split("do not quote from this field",-1).length-1);
    }

    @Test void pageRefusesExistingAndRepositoryOutput() throws Exception {
        Map<String,String> props=inputs();
        props.put("out",RealRunClassAFixtures.dump().resolve("forbidden-review").toString());
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
        props.put("out",temp.resolve("review").toString());
        RealRunClassAReviewSheetOperator.render(props);
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
    }

    @Test void pageRefusesSubstituteInstruction() throws Exception {
        Map<String,String> props=inputs();
        Path substitute=temp.resolve("instruction.md"); Files.writeString(substitute,"Different rubric\n");
        props.put("instruction",substitute.toString());
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
    }

    @Test void pageExcludesUndrawnPairAndItsVerdicts() throws Exception {
        Map<String,String> props=inputs();
        Path copy=temp.resolve("second-dump"); Files.createDirectory(copy);
        Path packets=copy.resolve("packets"); Files.createDirectory(packets);
        Path original=Path.of(props.get("packets")).resolve("NOTE_ADAPTIVE.jsonl");
        String line=Files.readString(original).strip();
        String hidden=line.replace("blind-00001","blind-00003")
                .replace("blind-00002","blind-00004").replace("Which boundary?","HIDDEN_NOT_REVIEWED?");
        Path packet=packets.resolve("NOTE_ADAPTIVE.jsonl");
        Files.writeString(packet,line+"\n"+hidden+"\n");
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(Path.of(props.get("seal"))));
        ((ObjectNode)seal.path("packetFiles").get(0)).put("sha256",FreezeRecord.sha256(packet)).put("lines",2);
        Path sealFile=copy.resolve("seal.json"); Files.writeString(sealFile,seal.toString());
        Files.writeString(copy.resolve("seal.json.sha256"),FreezeRecord.sha256(sealFile)+"\n");
        props.put("packets",packets.toString()); props.put("seal",sealFile.toString());
        props.put("sealSha256",FreezeRecord.sha256(sealFile));
        for(String role:List.of("P","S")) {
            Path score=Path.of(props.get(role.toLowerCase()));
            Files.writeString(score,Files.readString(score)
                    +RealRunClassAFixtures.clean("blind-00003",role)+"\n"
                    +RealRunClassAFixtures.clean("blind-00004",role)+"\n");
        }
        RealRunClassAReviewSheetOperator.render(props);
        String html=Files.readString(Path.of(props.get("out")).resolve("review.html"));
        assertFalse(html.contains("HIDDEN_NOT_REVIEWED"));
        assertFalse(html.contains("blind-00003"));
        assertFalse(html.contains("blind-00004"));
        assertTrue(html.contains("blind-00001") && html.contains("blind-00002"));
    }

    @Test void pageMarksMissingScorerRowWithoutInventingVerdict() throws Exception {
        Map<String,String> props=inputs();
        Files.writeString(Path.of(props.get("s")),RealRunClassAFixtures.clean("blind-00001","S")+"\n");
        RealRunClassAReviewSheetOperator.render(props);
        String html=Files.readString(Path.of(props.get("out")).resolve("review.html"));
        assertTrue(html.contains("S verdict: MISSING"));
        String second=html.substring(html.indexOf("blind-00002"),html.indexOf("</article>",html.indexOf("blind-00002")));
        assertFalse(second.contains("S verdict: CLEAN"));
    }

    @Test void pageRefusesReviewerIdentityReusedAcrossRoles() throws Exception {
        Map<String,String> props=inputs();
        var s=RealRunClassAFixtures.clean("blind-00001","S");
        s.put("reviewerId","reviewer-P");
        Files.writeString(Path.of(props.get("s")),s+"\n"+RealRunClassAFixtures.clean("blind-00002","S")+"\n");
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
    }

    @Test void pageRefusesPathAndModelTextFromScorerRationale() throws Exception {
        for(String leak:List.of("/private/secret/file", "gpt-6-sol", "LUNA", "arm=BASELINE_MINI", "BASELINE")) {
            Files.deleteIfExists(temp.resolve("draw.jsonl"));
            Map<String,String> props=inputs();
            var s=RealRunClassAFixtures.clean("blind-00001","S");
            s.put("ambiguityClass","MINOR_WORDING").put("borderline",true)
                    .put("rationale","This mentions "+leak)
                    .put("rationaleQuote","Which boundary?").put("rootCause","GENERATOR");
            Files.writeString(Path.of(props.get("s")),s+"\n"+RealRunClassAFixtures.clean("blind-00002","S")+"\n");
            assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
        }
    }

    /** Draw, page and converter over one pair for each of the eight frozen stems, as the real packets name them. */
    @Test void drawPageAndConverterAcceptAllEightFrozenStems() throws Exception {
        List<String> frozen=List.of("BOARD_EXAM","INTERVIEW_GENERATION","NOTE_ADAPTIVE","PLAN_ADAPTIVE",
                "TEACHER_QUIZ","LONG_EXAM_DIRECT","LONG_EXAM_LONG_EXAM_POOL","LONG_EXAM_BOARD_EXAM_POOL");
        Map<String,String> props=inputs();
        String line=Files.readString(Path.of(props.get("packets")).resolve("NOTE_ADAPTIVE.jsonl")).strip();
        Path copy=temp.resolve("eight-dump"); Files.createDirectory(copy);
        Path packets=copy.resolve("packets"); Files.createDirectory(packets);
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(Path.of(props.get("seal"))));
        var files=seal.putArray("packetFiles");
        List<String> p=new java.util.ArrayList<>(),s=new java.util.ArrayList<>();
        for(int i=0;i<frozen.size();i++) {
            String first=String.format("blind-%05d",2*i+11),second=String.format("blind-%05d",2*i+12);
            Path packet=packets.resolve(frozen.get(i)+".jsonl");
            Files.writeString(packet,line.replace("blind-00001",first).replace("blind-00002",second)+"\n");
            for(String id:List.of(first,second)) {
                p.add(RealRunClassAFixtures.clean(id,"P").toString());
                if(!id.equals("blind-00011")) s.add(RealRunClassAFixtures.clean(id,"S").toString());
            }
        }
        frozen.stream().sorted().forEach(stem -> {
            try {
                files.addObject().put("name",stem+".jsonl")
                        .put("sha256",FreezeRecord.sha256(packets.resolve(stem+".jsonl"))).put("lines",1);
            } catch(Exception failure) { throw new IllegalStateException(failure); }
        });
        seal.put("lineCount",16);
        Path sealFile=copy.resolve("seal.json"); Files.writeString(sealFile,seal.toString());
        Files.writeString(copy.resolve("seal.json.sha256"),FreezeRecord.sha256(sealFile)+"\n");
        Path registry=Path.of(props.get("registry"));
        String digest=FreezeRecord.sha256(registry);
        Path missing=copy.resolve("missing.json");
        Files.writeString(missing,"{\"P\":[],\"S\":[\"blind-00011\"]}\n");
        Path pFile=Path.of(props.get("p")),sFile=Path.of(props.get("s"));
        Files.write(pFile,p); Files.write(sFile,s);
        Path draw=copy.resolve("draw.jsonl");
        RealRunClassADrawOperatorTest.draw(packets,RealRunClassAFixtures.mapping(),pFile,sFile,registry,digest,
                RealRunClassAFixtures.invocations(temp,digest),RealRunClassAFixtures.plan(temp,3),draw,
                RealRunClassAFixtures.CLOCK,RealRunDeclaredMissing.load(missing.toString()));
        var entries=new DrawLog(draw).entries();
        assertEquals(new java.util.TreeSet<>(frozen),
                entries.stream().map(DrawLog.Entry::workflow).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new)));
        assertEquals(7,entries.stream().mapToInt(entry->entry.selectedPairIds().size()).sum());
        props.put("packets",packets.toString()); props.put("seal",sealFile.toString());
        props.put("sealSha256",FreezeRecord.sha256(sealFile)); props.put("draw",draw.toString());
        props.put("missing",missing.toString());
        String status=RealRunClassAReviewSheetOperator.render(props);
        assertTrue(status.contains("pairs 8 items 16"),status);
        props.put("template",Path.of(props.get("out")).resolve("scores-list-template.txt").toString());
        Path list=temp.resolve("filled-eight.txt");
        Files.write(list,Files.readAllLines(Path.of(props.get("template"))).stream()
                .map(row->row.replace("{}",cleanValue().toString())).toList());
        props.put("list",list.toString()); props.put("out",temp.resolve("H-eight.jsonl").toString());
        assertTrue(RealRunClassAScoreListConverter.convert(props).contains("items 16"));
    }

    @Test void pageShowsAMandatoryPairThatWasNeverDrawn() throws Exception {
        Map<String,String> props=inputs();
        Path copy=temp.resolve("mandatory-dump"); Files.createDirectory(copy);
        Path packets=copy.resolve("packets"); Files.createDirectory(packets);
        String line=Files.readString(Path.of(props.get("packets")).resolve("NOTE_ADAPTIVE.jsonl")).strip();
        Path packet=packets.resolve("NOTE_ADAPTIVE.jsonl");
        Files.writeString(packet,line+"\n"+line.replace("blind-00001","blind-00003")
                .replace("blind-00002","blind-00004")+"\n");
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(Path.of(props.get("seal"))));
        ((ObjectNode)seal.path("packetFiles").get(0)).put("sha256",FreezeRecord.sha256(packet)).put("lines",2);
        seal.put("lineCount",4);
        Path sealFile=copy.resolve("seal.json"); Files.writeString(sealFile,seal.toString());
        Files.writeString(copy.resolve("seal.json.sha256"),FreezeRecord.sha256(sealFile)+"\n");
        props.put("packets",packets.toString()); props.put("seal",sealFile.toString());
        props.put("sealSha256",FreezeRecord.sha256(sealFile));
        for(String role:List.of("P","S")) {
            Path score=Path.of(props.get(role.toLowerCase()));
            var second=RealRunClassAFixtures.clean("blind-00003",role);
            if(role.equals("S")) second.put("borderline",true)
                    .put("rationale","The question wording could be tighter.")
                    .put("rationaleQuote","Which boundary?").put("rootCause","GENERATOR");
            Files.writeString(score,Files.readString(score)+second+"\n"
                    +RealRunClassAFixtures.clean("blind-00004",role)+"\n");
        }
        assertTrue(RealRunClassAReviewSheetOperator.render(props).contains("pairs 2 items 4"));
    }

    /** Re-seals the synthetic packet with a different source note. */
    private Map<String,String> withNote(String note,String folder) throws Exception {
        Map<String,String> props=inputs();
        Path copy=temp.resolve(folder); Files.createDirectory(copy);
        Path packets=copy.resolve("packets"); Files.createDirectory(packets);
        Path packet=packets.resolve("NOTE_ADAPTIVE.jsonl");
        Files.writeString(packet,Files.readString(Path.of(props.get("packets")).resolve("NOTE_ADAPTIVE.jsonl"))
                .replace("Cells have membranes.",note));
        ObjectNode seal=(ObjectNode)IntegritySupport.JSON.readTree(Files.readString(Path.of(props.get("seal"))));
        ((ObjectNode)seal.path("packetFiles").get(0)).put("sha256",FreezeRecord.sha256(packet));
        Path sealFile=copy.resolve("seal.json"); Files.writeString(sealFile,seal.toString());
        Files.writeString(copy.resolve("seal.json.sha256"),FreezeRecord.sha256(sealFile)+"\n");
        props.put("packets",packets.toString()); props.put("seal",sealFile.toString());
        props.put("sealSha256",FreezeRecord.sha256(sealFile));
        return props;
    }

    @Test void pageAcceptsOrdinaryWordsAndPathsInQuestionContent() throws Exception {
        Map<String,String> props=withNote("Cells have membranes. A candidate sets a baseline in src/main/java/app.","words");
        assertTrue(RealRunClassAReviewSheetOperator.render(props).contains("PASS"));
        String page=Files.readString(Path.of(props.get("out")).resolve("review.html"));
        assertTrue(page.contains("A candidate sets a baseline in src/main/java/app."));
        assertFalse(page.indexOf('\u0001')>=0 || page.indexOf('\u0002')>=0);
    }

    @Test void pageAcceptsAScorerCommentThatEchoesItsPairsWording() throws Exception {
        Map<String,String> props=withNote("Cells have membranes. A candidate answers.","echo");
        var s=RealRunClassAFixtures.clean("blind-00001","S");
        s.put("borderline",true).put("rationale","The candidate wording could be tighter.")
                .put("rationaleQuote","Which boundary?").put("rootCause","GENERATOR");
        Files.writeString(Path.of(props.get("s")),s+"\n"+RealRunClassAFixtures.clean("blind-00002","S")+"\n");
        assertTrue(RealRunClassAReviewSheetOperator.render(props).contains("PASS"));
    }

    @Test void pageStillRefusesAModelIdInContent() throws Exception {
        Map<String,String> props=withNote("Cells have membranes. Written by gpt-6-luna.","model");
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
        assertFalse(Files.exists(Path.of(props.get("out"))));
    }

    @Test void converterProducesV2HRowsAndDerivesChoiceFacts() throws Exception {
        Map<String,String> props=ready();
        String status=RealRunClassAScoreListConverter.convert(props);
        assertTrue(status.contains("items 2"));
        var rows=ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(Path.of(props.get("packets"))),
                Path.of(props.get("p")),Path.of(props.get("s")),Path.of(props.get("out")),
                EvidenceMapping.load(Path.of(props.get("mapping"))));
        assertEquals(ClassAScoreSchemaV2.Verdict.CLEAN,rows.get("blind-00001").h().verdict());
        assertEquals(1,rows.get("blind-00002").h().row().path("defensibleAnswerCount").asInt());
        assertTrue(rows.get("blind-00002").h().row().path("keyDefensible").asBoolean());
        assertEquals("NONE",rows.get("blind-00002").h().row().path("ambiguityClass").asText());
        assertEquals(Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(Path.of(props.get("out"))));
    }

    @Test void converterDerivesCriticalClearReasonFromValidScorer() throws Exception {
        Map<String,String> props=ready();
        var p=RealRunClassAFixtures.clean("blind-00001","P");
        p.put("critical",true).put("criticalType","EXPLANATION_CONTRADICTS_KEY")
                .put("rationale","The explanation would mislead the learner.")
                .put("rationaleQuote","Which boundary?").put("rootCause","GENERATOR");
        Files.writeString(Path.of(props.get("p")),p+"\n"+RealRunClassAFixtures.clean("blind-00002","P")+"\n");
        ObjectNode clean=cleanValue();
        clean.put("rationale","I checked the packet and found no defect.")
                .put("rationaleQuote","Which boundary?");
        filled(props,clean,cleanValue());
        RealRunClassAScoreListConverter.convert(props);
        var rows=ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(Path.of(props.get("packets"))),
                Path.of(props.get("p")),Path.of(props.get("s")),Path.of(props.get("out")),
                EvidenceMapping.load(Path.of(props.get("mapping"))));
        assertEquals("REVIEWED_NOT_DEFECT",rows.get("blind-00001").h().row().path("humanClearReason").asText());
    }

    @Test void converterRejectsReorderedUnknownMissingAndExtraLines() throws Exception {
        Map<String,String> props=ready();
        Path list=Path.of(props.get("list"));
        List<String> original=Files.readAllLines(list);
        for(String body:List.of(original.get(1)+"\n"+original.get(0)+"\n",
                original.get(0).replace("blind-00001","blind-99999")+"\n"+original.get(1)+"\n",
                original.get(0)+"\n",String.join("\n",original)+"\n"+original.get(0)+"\n")) {
            Files.writeString(list,body);
            assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
        }
    }

    @Test void converterRejectsUnknownValueGrammarAndDerivedContradictions() throws Exception {
        Map<String,String> props=ready();
        for(String field:List.of("verdict","criticalType","minorWording","answerCount")) {
            ObjectNode bad=cleanValue();
            switch(field) {
                case "verdict" -> bad.put(field,"UNKNOWN");
                case "criticalType" -> bad.put(field,"UNKNOWN");
                case "minorWording" -> bad.put(field,"yes");
                default -> bad.put(field,1);
            }
            filled(props,bad,cleanValue());
            assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
        }
        ObjectNode wrongKey=cleanValue();
        wrongKey.putArray("defensibleChoiceIds").add(1);
        filled(props,wrongKey,cleanValue());
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
    }

    @Test void converterRefusesRepositoryAndExistingOutputAndRoundTwo() throws Exception {
        Map<String,String> props=ready();
        props.put("out",RealRunClassAFixtures.dump().resolve("H.jsonl").toString());
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
        props.put("out",temp.resolve("H.jsonl").toString());
        RealRunClassAScoreListConverter.convert(props);
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
        props.put("out",temp.resolve("H2.jsonl").toString()); props.put("round","2");
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
    }

    @Test void pageRefusesWrongSealDigest() throws Exception {
        Map<String,String> props=inputs();
        props.put("sealSha256","0".repeat(64));
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
    }

    @Test void pageRefusesPairDrawnTwice() throws Exception {
        Map<String,String> props=inputs();
        ObjectNode again=IntegritySupport.JSON.createObjectNode();
        again.put("workflow",RealRunClassAFixtures.STEM).put("purpose",SeedStreamRegistry.EXPANSION)
                .put("round",1).put("frameSha256","a".repeat(64)).put("frameSize",1)
                .put("count",1).put("exhausted",false).put("registrySha256","b".repeat(64))
                .put("clockUtc",RealRunClassAFixtures.CLOCK);
        again.putArray("selectedPairIds").add("NOTE_ADAPTIVE#1");
        new DrawLog(Path.of(props.get("draw"))).append(again);
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAReviewSheetOperator.render(props));
    }

    @Test void converterRefusesTemplateLongerThanTheReviewItems() throws Exception {
        Map<String,String> props=ready();
        Path template=Path.of(props.get("template"));
        Files.writeString(template,Files.readString(template)+"blind-extra output A: {}\n");
        assertThrows(RealRunClassAReviewSupport.Refused.class,()->RealRunClassAScoreListConverter.convert(props));
    }

    @Test void ownerEntryPointsAreOptIn() {
        if(System.getProperty(RealRunClassAReviewSheetOperator.PREFIX+"out")!=null)
            assertEquals(0,RealRunClassAReviewSheetOperator.run(RealRunClassAReviewSheetOperator.systemProperties(),System.out));
        if(System.getProperty(RealRunClassAScoreListConverter.PREFIX+"out")!=null)
            assertEquals(0,RealRunClassAScoreListConverter.run(RealRunClassAScoreListConverter.systemProperties(),System.out));
    }
}
