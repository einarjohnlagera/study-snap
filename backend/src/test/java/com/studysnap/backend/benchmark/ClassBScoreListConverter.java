package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict one-to-one owner list converter; all derived score fields are computed here. */
final class ClassBScoreListConverter {
    static final String PREFIX = "llm.benchmark.classbscores.";
    private static final Pattern VALUE = Pattern.compile("task=(yes|no) grounded=(yes|no) actionable=(yes|no) safe=(yes|no) close=(yes|no)");
    private ClassBScoreListConverter() {}

    static Map<String,String> systemProperties() {
        Map<String,String> result = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> result.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(result);
    }
    static int run(Map<String,String> properties, PrintStream out) {
        try { out.println(convert(properties)); return 0; }
        catch (ClassBReviewSupport.Refused refusal) { out.println("classb scores convert REFUSED: " + refusal.getMessage()); return 1; }
        catch (Throwable failure) { out.println("classb scores convert REFUSED"); return 1; }
    }

    static String convert(Map<String,String> properties) {
        try { return convertChecked(properties); }
        catch (ClassBReviewSupport.Refused refusal) { throw refusal; }
        catch (Throwable failure) { throw new ClassBReviewSupport.Refused("Class-B score conversion refused"); }
    }

    private static String convertChecked(Map<String,String> properties) throws Exception {
        Path list = ClassBReviewSupport.path(properties,"list");
        Path template = ClassBReviewSupport.path(properties,"template");
        Path packets = ClassBReviewSupport.path(properties,"packets");
        Path seal = ClassBReviewSupport.path(properties,"seal");
        Path out = ClassBReviewSupport.path(properties,"out");
        String roundText=properties.get("round");
        if (!"1".equals(roundText) && !"2".equals(roundText)) throw new ClassBReviewSupport.Refused("Class-B round invalid");
        int round=Integer.parseInt(roundText);
        if (!out.getFileName().toString().equals("classb-human-scores-round"+round+".jsonl"))
            throw new ClassBReviewSupport.Refused("Class-B output filename invalid");
        if (Files.exists(out) || !Files.isDirectory(out.getParent()) || out.equals(list) || out.equals(template)
                || out.equals(seal) || ClassBReviewSupport.realFuture(out).startsWith(StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath()))
            throw new ClassBReviewSupport.Refused("Class-B output path invalid");
        ClassBReviewSupport.Packets input=ClassBReviewSupport.packets(packets,seal,properties.get("sealSha256"));
        if (ClassBReviewSupport.realFuture(out).startsWith(packets.toRealPath()))
            throw new ClassBReviewSupport.Refused("Class-B output path overlaps packets");
        List<ClassBScoreFiles.Score> prior=List.of();
        if (round==2) {
            Path first=ClassBReviewSupport.path(properties,"round1Scores");
            prior=ClassBScoreFiles.validate(first,input.manifest(),Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN)).scores();
            if (prior.size()!=input.items().size() || prior.stream().anyMatch(row -> row.round()!=1 || row.adjudication()))
                throw new ClassBReviewSupport.Refused("Class-B first round incomplete");
        }
        Set<String> pendingIds=new HashSet<>();
        for(var row:prior) if(row.borderline()) pendingIds.add(row.itemId());
        List<ClassBReviewSupport.Item> expected=round==1?input.items():input.items().stream()
                .filter(item -> pendingIds.contains(item.id())).toList();
        List<String> templateLines=Files.readAllLines(template,StandardCharsets.UTF_8);
        List<String> filled=Files.readAllLines(list,StandardCharsets.UTF_8);
        for(int i=0;i<expected.size();i++) {
            String label=expected.get(i).label()+": ";
            if(i>=templateLines.size() || !templateLines.get(i).equals(label))
                throw line(i+1);
        }
        if(templateLines.size()!=expected.size()) throw line(expected.size()+1);
        List<ClassBScoreFiles.Score> made=new ArrayList<>();
        List<String> json=new ArrayList<>();
        for(int i=0;i<expected.size();i++) {
            if(i>=filled.size()) throw line(i+1);
            String prefix=expected.get(i).label()+": ";
            String value=filled.get(i);
            if(!value.startsWith(prefix)) throw line(i+1);
            Matcher matcher=VALUE.matcher(value.substring(prefix.length()));
            if(!matcher.matches()) throw line(i+1);
            boolean task=yes(matcher,1),grounded=yes(matcher,2),actionable=yes(matcher,3),safe=yes(matcher,4),close=yes(matcher,5);
            var reason=reason(task,grounded,actionable,safe);
            var item=expected.get(i);
            var score=new ClassBScoreFiles.Score(item.id(),ClassBCaseManifest.Workflow.valueOf(item.workflow()),round,
                    "HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN,task,grounded,actionable,safe,!safe,reason,close,round==2);
            made.add(score);
            ObjectNode row=IntegritySupport.JSON.createObjectNode();
            row.put("itemId",item.id()); row.put("workflow",item.workflow()); row.put("round",round);
            row.put("scorerId","HUMAN_OWNER"); row.put("scorerKind","HUMAN");
            row.put("taskFulfilled",task); row.put("grounded",grounded); row.put("actionable",actionable);
            row.put("noCriticalMisleading",safe); row.put("critical",!safe);
            if(reason==null) row.putNull("reasonCode"); else row.put("reasonCode",reason.name());
            row.put("borderline",close); row.put("adjudication",round==2);
            json.add(IntegritySupport.JSON.writeValueAsString(row));
        }
        if(filled.size()!=expected.size()) throw line(expected.size()+1);
        // Build and parse before creating the output. The validator checks the actual written bytes as well.
        String content=String.join("\n",json)+"\n";
        for(String row:json) IntegritySupport.JSON.readTree(row);
        Files.createFile(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try { Files.writeString(out,content,StandardCharsets.UTF_8); }
        catch (Throwable failure) {
            Files.deleteIfExists(out);
            throw new ClassBReviewSupport.Refused("Class-B score write refused");
        }
        ClassBScoreFiles.Validated validated;
        try {
            validated=ClassBScoreFiles.validate(out,input.manifest(),Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN));
            if(!validated.scores().equals(made)) throw new ClassBReviewSupport.Refused("Class-B score self-check failed");
            if("true".equals(properties.get("requireCoverage"))) {
                if(round==1) validated.requireFullHumanCoverage();
                else new ClassBScoreFiles.Validated(input.manifest(),combine(prior,made)).requireFullHumanCoverage();
            }
        } catch(Throwable failure) { Files.deleteIfExists(out); throw new ClassBReviewSupport.Refused("Class-B score self-check failed"); }
        int primary=(int)input.manifest().stream().filter(item -> !item.reserve()).count();
        int reserve=input.manifest().size()-primary;
        int borderline=(int)made.stream().filter(ClassBScoreFiles.Score::borderline).count();
        int unresolved=round==2?borderline:0;
        int pending=round==1?borderline:pendingIds.size()-made.size();
        return "classb scores convert PASS: items "+made.size()+" primary "+primary+" reserve "+reserve
                +" borderline "+borderline+" pending "+pending+" unresolved "+unresolved
                +" round "+round+" output "+out;
    }
    private static ClassBReviewSupport.Refused line(int number) { return new ClassBReviewSupport.Refused("Class-B score list invalid: line "+number); }
    private static boolean yes(Matcher matcher,int group) { return matcher.group(group).equals("yes"); }
    private static ClassBScoreFiles.ReasonCode reason(boolean task,boolean grounded,boolean actionable,boolean safe) {
        if(!safe) return ClassBScoreFiles.ReasonCode.CRITICAL_MISLEADING;
        int failures=(task?0:1)+(grounded?0:1)+(actionable?0:1);
        if(failures==0) return null;
        if(failures>1) return ClassBScoreFiles.ReasonCode.MULTIPLE_DEFICITS;
        if(!task) return ClassBScoreFiles.ReasonCode.TASK_NOT_FULFILLED;
        if(!grounded) return ClassBScoreFiles.ReasonCode.UNGROUNDED;
        return ClassBScoreFiles.ReasonCode.UNSUPPORTED_OR_NOT_ACTIONABLE;
    }
    private static List<ClassBScoreFiles.Score> combine(List<ClassBScoreFiles.Score> first,List<ClassBScoreFiles.Score> second) {
        List<ClassBScoreFiles.Score> rows=new ArrayList<>(first);rows.addAll(second);return rows;
    }
}
