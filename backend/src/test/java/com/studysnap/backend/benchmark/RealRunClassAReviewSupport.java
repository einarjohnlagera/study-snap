package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Key-free, sealed inputs shared by the owner page and H-list converter. */
final class RealRunClassAReviewSupport {
    record Pair(String id, String workflow, JsonNode packet) {}
    record Item(String id, String placement, JsonNode question,
                List<String> sources, ClassAScoreFilesV2.Slot p, ClassAScoreFilesV2.Slot s) {
        String label() { return id + " output " + placement; }
    }
    record Inputs(List<Pair> pairs, List<Item> items, ClassAPacketIndex index,
                  EvidenceMapping mapping) {}
    static final class Refused extends RuntimeException {
        Refused(String message) { super(message); }
    }
    private RealRunClassAReviewSupport() {}

    static Path path(Map<String,String> properties, String name) {
        try {
            Path path = Path.of(properties.get(name));
            if (!path.isAbsolute() || !path.equals(path.normalize())) throw new Refused("Invalid path: " + name);
            return path;
        } catch (Exception exception) { throw new Refused("Invalid path: " + name); }
    }

    static void outputPath(Path out, Path... inputs) throws Exception {
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
        Path resolved = ClassBReviewSupport.realFuture(out);
        if (Files.exists(out, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(out.getParent())
                || out.startsWith(repo) || resolved.startsWith(repo)) throw new Refused("Output path refused");
        for (Path input : inputs) {
            Path real = ClassBReviewSupport.realFuture(input);
            if (out.startsWith(input) || input.startsWith(out) || resolved.startsWith(real) || real.startsWith(resolved))
                throw new Refused("Output overlaps input");
        }
    }

    static Inputs load(Map<String,String> properties) throws Exception {
        Path packets = path(properties,"packets"), sealFile = path(properties,"seal");
        Path drawFile = path(properties,"draw"), pFile = path(properties,"p"), sFile = path(properties,"s");
        Path mappingFile = path(properties,"mapping");
        String digest = properties.get("sealSha256");
        if (digest == null || !digest.matches("[0-9a-f]{64}") || !FreezeRecord.sha256(sealFile).equals(digest))
            throw new Refused("Seal digest differs");
        ArmKeySeal.Seal seal = ArmKeySeal.load(sealFile);
        ArmKeySeal.verifyPackets(packets, seal);
        ClassAPacketIndex index = ClassAPacketIndex.load(packets);
        PairMap pairMap = PairMap.fromPackets(packets);
        EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
        Map<String,ClassAScoreFilesV2.Slot> p = scores(pFile, "P", index, mapping);
        Map<String,ClassAScoreFilesV2.Slot> s = scores(sFile, "S", index, mapping);
        Set<String> pReviewers=reviewers(pFile), sReviewers=reviewers(sFile);
        pReviewers.retainAll(sReviewers);
        if(!pReviewers.isEmpty()) throw new Refused("Scorer reviewer identity crosses roles");
        Set<String> drawn = new HashSet<>();
        for (DrawLog.Entry entry : DrawLog.validate(drawFile)) {
            for (String id : entry.selectedPairIds()) {
                if (!entry.workflow().equals(pairMap.workflowOf(id)) || !drawn.add(id))
                    throw new Refused("Draw pair invalid or repeated");
            }
        }
        // The human reads every mandatory pair (preregistration pair-level set M) plus the drawn spot-check pairs,
        // the same set the results code requires before a lock.
        Set<String> required;
        Path emptyH = Files.createTempFile(drawFile.toAbsolutePath().getParent(), "real-run-classa-empty-h-", ".jsonl");
        try {
            ReviewSets sets = ReviewSets.compute(pairMap,
                    ClassAScoreFilesV2.loadBlind(index, pFile, sFile, emptyH, mapping), mapping);
            required = new HashSet<>(sets.mandatory());  // the draw itself is verified by the results code
            required.addAll(drawn);
        } finally { Files.deleteIfExists(emptyH); }
        if (required.isEmpty()) throw new Refused("No review pairs");
        Map<String,Pair> byId = new LinkedHashMap<>();
        for (ArmKeySeal.PacketFile file : seal.packetFiles()) {
            String workflow = file.name().substring(0,file.name().length()-6);
            List<String> lines = Files.readAllLines(packets.resolve(file.name()), StandardCharsets.UTF_8);
            for (int i=0;i<lines.size();i++) {
                String id = workflow + "#" + (i+1);
                if (required.contains(id)) byId.put(id,new Pair(id,workflow,ClassAScoreSchemaV2.parse(lines.get(i))));
            }
        }
        if (byId.size()!=required.size()) throw new Refused("Review pair missing from packets");
        List<Item> items = new ArrayList<>();
        for (Pair pair : byId.values()) {
            List<String> sources = new ArrayList<>();
            for (JsonNode source : pair.packet().path("sourceNoteTexts")) sources.add(source.asText());
            for (String placement : List.of("A","B")) {
                JsonNode output = null;
                for (JsonNode candidate : pair.packet().path("outputs"))
                    if (placement.equals(candidate.path("placement").asText())) output = candidate;
                if (output == null) throw new Refused("Placement missing");
                for (JsonNode item : output.path("items")) {
                    String id = item.path("itemId").asText();
                    if (!pair.id().equals(pairMap.pairOf(id)) || !placement.equals(pairMap.placementOf(id)))
                        throw new Refused("Item placement differs");
                    items.add(new Item(id,placement,item.path("question"),List.copyOf(sources),
                            p.getOrDefault(id,ClassAScoreFilesV2.Slot.missing()),
                            s.getOrDefault(id,ClassAScoreFilesV2.Slot.missing())));
                }
            }
        }
        if (items.isEmpty()) throw new Refused("No review items");
        return new Inputs(List.copyOf(byId.values()),List.copyOf(items),index,mapping);
    }

    private static Map<String,ClassAScoreFilesV2.Slot> scores(Path file, String role, ClassAPacketIndex index,
                                                EvidenceMapping mapping) throws Exception {
        Map<String,ClassAScoreFilesV2.Slot> result = new HashMap<>();
        for (String line : Files.readAllLines(file,StandardCharsets.UTF_8)) {
            if (line.isBlank()) throw new Refused("Blank scorer row");
            JsonNode row = ClassAScoreSchemaV2.parse(line);
            String id = row.path("id").asText();
            if (!role.equals(row.path("scorerRole").asText()) || index.get(id)==null
                    || result.containsKey(id)) throw new Refused("Scorer identity invalid");
            try {
                ClassAScoreSchemaV2.validate(row,index.get(id),mapping);
                result.put(id,ClassAScoreFilesV2.Slot.ok(row));
            } catch (ClassAScoreSchemaV2.InvalidRow invalid) {
                result.put(id,ClassAScoreFilesV2.Slot.invalid(invalid));
            }
        }
        return Map.copyOf(result);
    }
    private static Set<String> reviewers(Path file) throws Exception {
        Set<String> ids=new HashSet<>();
        for(String line:Files.readAllLines(file,StandardCharsets.UTF_8)) {
            JsonNode row=ClassAScoreSchemaV2.parse(line);
            String id=row.path("reviewerId").asText();
            if(!id.isBlank()) ids.add(id);
        }
        return ids;
    }
}
