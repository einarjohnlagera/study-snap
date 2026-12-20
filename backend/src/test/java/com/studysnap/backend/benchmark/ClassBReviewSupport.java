package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared seal, packet shape, and path checks for the two key-free owner tools. */
final class ClassBReviewSupport {
    static final class Refused extends RuntimeException {
        Refused(String message) { super(message); }
    }
    record Item(String id, String workflow, String placement, String output) {
        String label() { return id + " " + workflow + " output " + placement; }
    }
    record Pair(String workflow, JsonNode fixture, Item a, Item b) {}
    record Packets(List<Pair> pairs, List<Item> items, List<ClassBScoreFiles.BlindItem> manifest) {}
    private static final Set<String> WORKFLOWS = Set.of("STUDY_TIP", "COLLECTION_COMPANION",
            "ASK_COMPANION", "INTERVIEW_CRITIQUE");
    private ClassBReviewSupport() {}

    static Path path(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null) throw new Refused("Missing class-B property: " + name);
        try {
            Path result = Path.of(value);
            if (!result.isAbsolute() || !result.normalize().equals(result))
                throw new Refused("Invalid class-B path: " + name);
            return result;
        } catch (IllegalArgumentException exception) { throw new Refused("Invalid class-B path: " + name); }
    }

    static void separate(Path out, Path packets, Path seal, Path keyParent, boolean directory) throws Exception {
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
        if (Files.exists(out, LinkOption.NOFOLLOW_LINKS)) throw new Refused("Class-B output already exists");
        if (out.startsWith(repo) || realFuture(out).startsWith(repo))
            throw new Refused("Class-B output must be outside repository");
        Path packetReal = packets.toRealPath();
        Path volumeReal = realFuture(keyParent); // deepest existing ancestor only: the volume may be unmounted and is never entered
        Path outReal = realFuture(out);
        Path sealReal = seal.toRealPath();
        if (out.startsWith(packets) || outReal.startsWith(packetReal)
                || out.startsWith(keyParent) || outReal.startsWith(volumeReal)
                || seal.startsWith(keyParent) || sealReal.startsWith(volumeReal))
            throw new Refused("Class-B paths overlap protected input");
        if (!Files.isDirectory(out.getParent()) || !directory && out.equals(seal))
            throw new Refused("Class-B output parent unavailable");
    }

    static Path realFuture(Path path) throws Exception {
        Path ancestor = path;
        List<Path> suffix = new ArrayList<>();
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
            suffix.add(0, ancestor.getFileName());
            ancestor = ancestor.getParent();
            if (ancestor == null) throw new Refused("Class-B path unavailable");
        }
        Path result = ancestor.toRealPath();
        for (Path part : suffix) result = result.resolve(part);
        return result.normalize();
    }

    static Packets packets(Path directory, Path sealFile, String digest) throws Exception {
        if (digest == null || !digest.matches("[0-9a-f]{64}")
                || !FreezeRecord.sha256(sealFile).equals(digest))
            throw new Refused("Class-B seal digest differs");
        ArmKeySeal.Seal seal = ArmKeySeal.load(sealFile);
        List<String> names;
        try (var stream = Files.list(directory)) {
            names = stream.map(file -> file.getFileName().toString()).sorted().toList();
        }
        if (!names.equals(seal.packetFiles().stream().map(ArmKeySeal.PacketFile::name).sorted().toList()))
            throw new Refused("Class-B packet file set differs");
        ArmKeySeal.verifyPackets(directory, seal);
        List<Pair> pairs = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (ArmKeySeal.PacketFile packet : seal.packetFiles()) {
            String workflow = packet.name().replaceFirst("\\.jsonl$", "");
            if (!WORKFLOWS.contains(workflow)) throw new Refused("Class-B packet workflow invalid");
            Path file = directory.resolve(packet.name());
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                JsonNode root = IntegritySupport.JSON.readTree(line);
                if (root == null || !root.isObject() || root.size() != 2
                        || !root.has("fixture") || !root.has("outputs"))
                    throw new Refused("Class-B packet shape invalid");
                JsonNode fixture = root.get("fixture"), outputs = root.get("outputs");
                if (fixture == null || !fixture.isObject() || !fixture.path("workflow").asText().equals(workflow)
                        || !fixture.path("reserve").isBoolean() || !allowed(fixture, workflow)
                        || !outputs.isArray() || outputs.size() != 2)
                    throw new Refused("Class-B packet shape invalid");
                Item first = item(outputs.get(0), workflow), second = item(outputs.get(1), workflow);
                Item a = first.placement().equals("A") ? first : second;
                Item b = first.placement().equals("B") ? first : second;
                if (!a.placement().equals("A") || !b.placement().equals("B")
                        || !ids.add(a.id()) || !ids.add(b.id()))
                    throw new Refused("Class-B placement invalid");
                pairs.add(new Pair(workflow, fixture, a, b));
            }
        }
        if (pairs.isEmpty()) throw new Refused("Class-B packets empty");
        pairs.sort(java.util.Comparator.comparingInt(pair -> Integer.parseInt(pair.a().id().substring(6))));
        for (Pair pair : pairs) { items.add(pair.a()); items.add(pair.b()); }
        List<ClassBScoreFiles.BlindItem> manifest = ReserveDecisionRecord.manifestFromPackets(directory);
        if (!items.stream().map(Item::id).toList().equals(manifest.stream().map(ClassBScoreFiles.BlindItem::itemId).toList()))
            throw new Refused("Class-B manifest differs");
        return new Packets(List.copyOf(pairs), List.copyOf(items), manifest);
    }

    private static boolean allowed(JsonNode node, String workflow) {
        Set<String> expected = switch (workflow) {
            case "STUDY_TIP" -> Set.of("workflow", "reserve", "incorrectQuestions");
            case "COLLECTION_COMPANION" -> Set.of("workflow", "reserve", "companionContext", "requestedSections");
            case "ASK_COMPANION" -> Set.of("workflow", "reserve", "companion", "priorTurns", "question");
            case "INTERVIEW_CRITIQUE" -> Set.of("workflow", "reserve", "interviewQuestion", "selectedChoiceIndex");
            default -> Set.of();
        };
        Set<String> actual = new HashSet<>(); node.fieldNames().forEachRemaining(actual::add);
        return actual.equals(expected) && expected.stream().allMatch(name -> !node.get(name).isNull());
    }

    private static Item item(JsonNode node, String workflow) {
        if (node == null || !node.isObject() || node.size() != 3
                || !node.path("itemId").isTextual() || !node.path("itemId").asText().matches("blind-[0-9]+")
                || !node.path("placement").isTextual() || !node.path("output").isTextual())
            throw new Refused("Class-B output shape invalid");
        return new Item(node.path("itemId").asText(), workflow,
                node.path("placement").asText(), node.path("output").asText());
    }

    static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
