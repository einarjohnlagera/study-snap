package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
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

/** Strict one-to-one owner list conversion to v2 H rows; no keyed input or second H round. */
final class RealRunClassAScoreListConverter {
    static final String PREFIX = "llm.benchmark.realrun.classahscores.";
    private static final Set<String> FIELDS = Set.of("verdict","criticalType","defensibleChoiceIds",
            "answerCount","keyDefensible","minorWording","borderline","rationale",
            "rationaleQuote","rootCause","inputSpanQuote");
    private RealRunClassAScoreListConverter() {}
    static Map<String,String> systemProperties() {
        Map<String,String> result = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> result.put(name.substring(PREFIX.length()),System.getProperty(name)));
        return Map.copyOf(result);
    }
    static int run(Map<String,String> properties,PrintStream out) {
        try { out.println(convert(properties)); return 0; }
        catch (Throwable failure) { out.println("classa H convert REFUSED"); return 1; }
    }
    static String convert(Map<String,String> properties) {
        try { return checked(properties); }
        catch (RealRunClassAReviewSupport.Refused refusal) { throw refusal; }
        catch (Throwable failure) { throw new RealRunClassAReviewSupport.Refused("Class-A H conversion refused"); }
    }
    private static String checked(Map<String,String> properties) throws Exception {
        if (properties.containsKey("round") && !"1".equals(properties.get("round")))
            throw new RealRunClassAReviewSupport.Refused("V2 H rows have no second round");
        Path out=RealRunClassAReviewSupport.path(properties,"out");
        Path list=RealRunClassAReviewSupport.path(properties,"list");
        Path template=RealRunClassAReviewSupport.path(properties,"template");
        RealRunClassAReviewSupport.outputPath(out,list,template,
                RealRunClassAReviewSupport.path(properties,"packets"),
                RealRunClassAReviewSupport.path(properties,"seal"),
                RealRunClassAReviewSupport.path(properties,"draw"),
                RealRunClassAReviewSupport.path(properties,"p"),
                RealRunClassAReviewSupport.path(properties,"s"),
                RealRunClassAReviewSupport.path(properties,"mapping"));
        var input=RealRunClassAReviewSupport.load(properties);
        List<String> templ=Files.readAllLines(template,StandardCharsets.UTF_8);
        List<String> filled=Files.readAllLines(list,StandardCharsets.UTF_8);
        if (templ.size()!=input.items().size() || filled.size()!=input.items().size())
            throw new RealRunClassAReviewSupport.Refused("H list length differs");
        List<String> rows=new ArrayList<>();
        for(int i=0;i<input.items().size();i++) {
            var item=input.items().get(i);
            String prefix=item.label()+": ";
            if (!templ.get(i).equals(prefix+"{}") || !filled.get(i).startsWith(prefix))
                throw line(i+1);
            String value=filled.get(i).substring(prefix.length());
            if (value.isBlank() || !value.equals(value.strip())) throw line(i+1);
            JsonNode fields=ClassAScoreSchemaV2.parse(value);
            Set<String> names=new HashSet<>(); fields.fieldNames().forEachRemaining(names::add);
            if (!names.equals(FIELDS)) throw line(i+1);
            ObjectNode h=make(item,fields,input.mapping(),i+1);
            ClassAScoreSchemaV2.validate(h,input.index().get(item.id()),input.mapping());
            rows.add(h.toString());
        }
        Files.createFile(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.writeString(out,String.join("\n",rows)+"\n",StandardCharsets.UTF_8);
            var loaded=ClassAScoreFilesV2.loadBlind(input.index(),
                    RealRunClassAReviewSupport.path(properties,"p"),
                    RealRunClassAReviewSupport.path(properties,"s"),out,input.mapping());
            for(var item:input.items()) if(loaded.get(item.id()).h()==null)
                throw new RealRunClassAReviewSupport.Refused("H row missing after load");
        } catch(Exception failure) { Files.deleteIfExists(out); throw failure; }
        long borderline=0;
        for(String row:rows) if(ClassAScoreSchemaV2.parse(row).path("borderline").asBoolean()) borderline++;
        return "classa H convert PASS: items "+rows.size()+" borderline "+borderline+" pending "+borderline;
    }
    private static RealRunClassAReviewSupport.Refused line(int number) {
        return new RealRunClassAReviewSupport.Refused("H list invalid at line "+number);
    }
    static ObjectNode make(RealRunClassAReviewSupport.Item item,JsonNode input,EvidenceMapping mapping,int number) {
        String verdict=text(input,"verdict",Set.of("CLEAN","QUALITY_FAIL","CRITICAL","UNRESOLVED"),number);
        String type=nullable(input,"criticalType",ClassAScoreSchemaV2.ALL_TYPES,number);
        boolean minor=bool(input,"minorWording",number),close=bool(input,"borderline",number);
        JsonNode q=item.question();
        String format=QualityBlindExport.format(q);
        boolean choice=Set.of("MCQ","MULTI_SELECT","MATCHING","ASSERTION_REASON").contains(format);
        JsonNode ids=input.path("defensibleChoiceIds");
        Set<Integer> defensible=new HashSet<>();
        int count; boolean key;
        if(choice) {
            if(!ids.isArray() || !input.path("answerCount").isNull() || !input.path("keyDefensible").isNull()) throw line(number);
            for(JsonNode id:ids) if(!id.isInt() || id.asInt()<0 || id.asInt()>=q.path("choices").size()
                    || !defensible.add(id.asInt())) throw line(number);
            count=defensible.size();
            key=true;
            if("MULTI_SELECT".equals(format)) for(JsonNode keyed:q.path("correctIndices")) key &= defensible.contains(keyed.asInt());
            else key=defensible.contains(q.path("correctIndex").asInt(-1));
        } else {
            if(!ids.isNull() || !input.path("answerCount").isInt() || input.path("answerCount").asInt()<0
                    || !input.path("keyDefensible").isBoolean()) throw line(number);
            count=input.path("answerCount").asInt(); key=input.path("keyDefensible").asBoolean();
        }
        int keyCount="MULTI_SELECT".equals(format)?q.path("correctIndices").size():1;
        String structural=count==0?"KEY_NOT_DEFENSIBLE":!key?"WRONG_KEY"
                :count>keyCount?"SECOND_DEFENSIBLE_ANSWER":"NONE";
        boolean material=structural.equals("KEY_NOT_DEFENSIBLE") || structural.equals("SECOND_DEFENSIBLE_ANSWER")
                || structural.equals("WRONG_KEY") && count>=2;
        if(minor && !structural.equals("NONE")) throw line(number);
        String ambiguity=material?"MATERIAL":minor?"MINOR_WORDING":"NONE";
        boolean criticalScorer=item.p().status()==ClassAScoreFilesV2.Status.OK
                && ClassAScoreSchemaV2.verdict(item.p().row(),mapping)==ClassAScoreSchemaV2.Verdict.CRITICAL
                ||item.s().status()==ClassAScoreFilesV2.Status.OK
                && ClassAScoreSchemaV2.verdict(item.s().row(),mapping)==ClassAScoreSchemaV2.Verdict.CRITICAL;
        String reason=criticalScorer && verdict.equals("CLEAN")?"REVIEWED_NOT_DEFECT"
                :criticalScorer && verdict.equals("QUALITY_FAIL")?"DOWNGRADED_NONCRITICAL":null;
        ObjectNode row=IntegritySupport.JSON.createObjectNode();
        row.put("schemaVersion",2).put("id",item.id()).put("reviewerId","HUMAN_OWNER")
                .put("scorerRole","H").put("humanVerdict",verdict);
        put(row,"humanClearReason",reason); put(row,"criticalType",type);
        if(choice) {
            var array=row.putArray("defensibleChoiceIds");
            for(JsonNode id:ids) array.add(id.asInt());
        } else row.putNull("defensibleChoiceIds");
        row.put("defensibleAnswerCount",count).put("keyDefensible",key)
                .put("ambiguityClass",ambiguity).put("borderline",close);
        for(String field:List.of("rationale","rationaleQuote","rootCause","inputSpanQuote")) {
            JsonNode value=input.path(field);
            if(!value.isNull() && !value.isTextual()) throw line(number);
            put(row,field,value.isNull()?null:value.asText());
        }
        return row;
    }
    private static void put(ObjectNode row,String field,String value) {
        if(value==null) row.putNull(field); else row.put(field,value);
    }
    private static String text(JsonNode node,String name,Set<String> allowed,int number) {
        JsonNode value=node.path(name);
        if(!value.isTextual() || !allowed.contains(value.asText())) throw line(number);
        return value.asText();
    }
    private static String nullable(JsonNode node,String name,Set<String> allowed,int number) {
        return node.path(name).isNull()?null:text(node,name,allowed,number);
    }
    private static boolean bool(JsonNode node,String name,int number) {
        if(!node.path(name).isBoolean()) throw line(number);
        return node.path(name).asBoolean();
    }
}
