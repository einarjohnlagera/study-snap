package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.config.OpenAiLlmConfig;
import com.studysnap.backend.config.OpenAiPromptResources;
import com.studysnap.backend.config.StudySnapProperties;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.entity.AskCompanionTurn;
import com.studysnap.backend.service.AskCompanionService;
import com.studysnap.backend.service.impl.OpenAiAskCompanionLlmService;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.net.HttpRetryException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Bounded, resumable owner recheck. All sensitive fixtures and arm mapping stay outside the packet. */
final class AskRecheck {
    static final String PREFIX = "llm.benchmark.askrecheck.";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String WORKFLOW = "ASK_COMPANION";
    private static final String BASELINE = "BASELINE", CANDIDATE = "CANDIDATE";
    private static final String[] ARMS = {BASELINE, CANDIDATE};
    private static final Set<String> OLD_REQUIRED = Set.of("old-00091", "old-00103", "old-00086", "old-00096");
    private static final BigDecimal CAP = new BigDecimal("1.00");
    private AskRecheck() {}
    record Case(String id, JsonNode fixture) {}
    record Inputs(List<Case> cases, Map<String,String> hashes, Path out, String reviewerRules) {}
    static final class Refused extends RuntimeException { Refused(String message) { super(message); } }
    private static final class Retryable extends RuntimeException {
        final long retryAfterSeconds;
        Retryable(String message) { this(message,0); }
        Retryable(String message,long retryAfterSeconds) { super(message); this.retryAfterSeconds=retryAfterSeconds; }
    }
    /** Waits before retry 1 to 4, so a short outage or rate limit cannot burn every retry at once. */
    private static final long[] BACKOFF_SECONDS = {5, 15, 30, 60};
    private static final long MAX_RETRY_AFTER_SECONDS = 120;
    interface Sleeper { void sleep(long seconds) throws InterruptedException; }
    static Sleeper sleeper = seconds -> Thread.sleep(seconds * 1000);
    /** Test override for a real local server; production keeps the three-minute read timeout. */
    static int readTimeoutMillis = 180_000;
    static String safeCode(String body) {
        try {
            String code=JSON.readTree(body).path("error").path("code").asText("");
            return code.matches("[a-z0-9_]{1,48}") ? code : "";
        } catch (Exception e) { return ""; }
    }
    private static final class Permanent extends RuntimeException { Permanent(String message) { super(message); } }
    private record Usage(long input, long output) {}

    static Map<String,String> systemProperties() {
        Map<String,String> result = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(n -> n.startsWith(PREFIX))
                .forEach(n -> result.put(n.substring(PREFIX.length()), System.getProperty(n)));
        return Map.copyOf(result);
    }
    static int execute(Map<String,String> props, PrintStream console, Supplier<String> key) {
        return execute(props, console, key, null);
    }
    static int execute(Map<String,String> props, PrintStream console, Supplier<String> key, ClientHttpRequestFactory stubFactory) {
        try {
            String mode = props.get("mode");
            if ("check".equals(mode)) console.println(check(props));
            else if ("run".equals(mode)) console.println(run(props, key, stubFactory));
            else if ("evaluate".equals(mode)) console.println(evaluate(props));
            else throw new Refused("mode must be check, run, or evaluate");
            return 0;
        } catch (Refused e) { console.println("ask recheck REFUSED: " + e.getMessage()); return 1; }
        catch (Throwable e) { console.println("ask recheck REFUSED"); return 1; }
    }
    private static Path path(Map<String,String> props, String name) {
        String value = props.get(name);
        if (value == null) throw new Refused("missing " + name);
        Path p = Path.of(value);
        if (!p.isAbsolute() || !p.normalize().equals(p)) throw new Refused("invalid " + name);
        return p;
    }
    private static String hash(Path p) throws IOException { return FreezeRecord.sha256(p); }
    private static Inputs inputs(Map<String,String> props) throws Exception {
        Path fresh = path(props,"freshCases"), old = path(props,"oldPacket"), criteria = path(props,"criteria");
        Path out = path(props,"out");
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
        if (out.startsWith(repo) || ClassBReviewSupport.realFuture(out).startsWith(repo)
                || Files.isSymbolicLink(out) || !Files.isDirectory(out.getParent())) throw new Refused("out must be outside repository");
        if (Files.exists(out) && (!Files.isDirectory(out, LinkOption.NOFOLLOW_LINKS)
                || !Files.getPosixFilePermissions(out).equals(PosixFilePermissions.fromString("rwx------"))))
            throw new Refused("out permissions invalid");
        for (Path p : List.of(fresh,old,criteria)) if (!Files.isRegularFile(p) || out.equals(p)
                || p.startsWith(out) || Files.isSymbolicLink(p)) throw new Refused("input path invalid");
        if (!old.getFileName().toString().equals("ASK_COMPANION.jsonl")) throw new Refused("old packet filename invalid");
        String promptRoot = "backend/src/main/resources/prompts/study-pack-v1/";
        Path system = repo.resolve(promptRoot + "ask-companion-system.txt");
        Path developer = repo.resolve(promptRoot + "ask-companion-developer.txt");
        Map<String,String> hashes = Map.of("casesSha256", hash(fresh), "criteriaSha256", hash(criteria),
                "systemPromptSha256", hash(system), "developerPromptSha256", hash(developer),
                "oldPacketSha256", hash(old));
        List<String> criteriaLines = Files.readAllLines(criteria, StandardCharsets.UTF_8);
        int rulesStart = criteriaLines.indexOf("## Reviewer rules");
        if (rulesStart < 0) throw new Refused("Reviewer rules missing");
        int rulesEnd = rulesStart + 1;
        while (rulesEnd < criteriaLines.size() && !criteriaLines.get(rulesEnd).startsWith("## ")) rulesEnd++;
        String reviewerRules = String.join("\n", criteriaLines.subList(rulesStart + 1, rulesEnd));
        if (reviewerRules.isBlank()) throw new Refused("Reviewer rules blank");
        List<Case> cases = new ArrayList<>(); Set<String> ids = new HashSet<>(); int answerable = 0;
        List<String> lines = Files.readAllLines(fresh, StandardCharsets.UTF_8);
        if (lines.size() != 12) throw new Refused("fresh case count");
        for (String line : lines) {
            JsonNode row = JSON.readTree(line);
            exact(row, Set.of("caseId","answerable","category","companion","priorTurns","question"));
            String id = row.path("caseId").asText();
            if (!id.matches("fresh-(0[1-9]|1[0-2])") || !ids.add(id)
                    || !row.path("answerable").isBoolean() || !row.path("category").isTextual()
                    || row.path("category").asText().isBlank()) throw new Refused("fresh case invalid");
            if (row.path("answerable").asBoolean()) answerable++;
            ObjectNode fixture = JSON.createObjectNode(); fixture.put("workflow",WORKFLOW); fixture.put("reserve",false);
            fixture.set("companion",row.get("companion")); fixture.set("priorTurns",row.get("priorTurns"));
            fixture.set("question",row.get("question")); validateFixture(fixture);
            cases.add(new Case(id,fixture));
        }
        if (answerable != 6) throw new Refused("fresh answerable count");
        String[] selected = props.getOrDefault("oldItemIds","").split(",",-1);
        if (selected.length != 4 || Set.of(selected).size() != 4) throw new Refused("four old ids required");
        Map<String,JsonNode> found = new HashMap<>(); Set<String> rowsUsed = new HashSet<>();
        int rowNumber = 0;
        for (String line : Files.readAllLines(old, StandardCharsets.UTF_8)) {
            rowNumber++; JsonNode row = JSON.readTree(line);
            exact(row,Set.of("fixture","outputs"));
            JsonNode fixture = row.path("fixture"), outputs = row.path("outputs");
            validateFixture(fixture);
            if (!outputs.isArray() || outputs.size()!=2) throw new Refused("old packet shape");
            Set<String> placements=new HashSet<>(), rowIds=new HashSet<>();
            for (JsonNode output : outputs) {
                exact(output,Set.of("itemId","placement","output"));
                String id = output.path("itemId").asText();
                if (!id.matches("blind-[0-9]+") || !rowIds.add(id) || !output.path("output").isTextual()
                        || !placements.add(output.path("placement").asText())) throw new Refused("old packet shape");
                for (String wanted : selected) if (wanted.equals(id)) {
                    if (!rowsUsed.add(Integer.toString(rowNumber))) throw new Refused("old ids overlap one row");
                    found.put(id,fixture.deepCopy());
                }
            }
            if (!placements.equals(Set.of("A","B"))) throw new Refused("old packet placement invalid");
        }
        if (found.size()!=4 || rowsUsed.size()!=4) throw new Refused("old ids missing or overlap");
        Set<String> oldCaseIds = new HashSet<>();
        for (String id : selected) {
            if (!id.matches("blind-[0-9]{5,}")) throw new Refused("old id invalid");
            String caseId = "old-" + id.substring(id.length()-5);
            if (!oldCaseIds.add(caseId)) throw new Refused("old case ids duplicate");
            cases.add(new Case(caseId,found.get(id)));
        }
        if (!oldCaseIds.equals(OLD_REQUIRED)) throw new Refused("old ids must cover fixed criteria cases");
        for (Case c : cases) {
            ObjectNode row = JSON.createObjectNode();
            row.set("fixture", c.fixture());
            List<BlindLeakRules.Hit> hits = BlindLeakRules.scanPacketLine(row.toString());
            if (!hits.isEmpty()) throw new Refused("identity screen " + c.id() + " " + hits.getFirst().rule());
        }
        return new Inputs(List.copyOf(cases),hashes,out,reviewerRules);
    }
    private static void exact(JsonNode node, Set<String> fields) {
        if (node==null || !node.isObject()) throw new Refused("input shape");
        Set<String> actual = new HashSet<>(); node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(fields)) throw new Refused("input fields");
    }
    private static void validateFixture(JsonNode fixture) {
        exact(fixture,Set.of("workflow","reserve","companion","priorTurns","question"));
        if (!WORKFLOW.equals(fixture.path("workflow").asText()) || !fixture.path("reserve").isBoolean()
                || !fixture.path("companion").isObject() || !fixture.path("priorTurns").isArray()
                || fixture.path("priorTurns").size() >= AskCompanionService.TURN_LIMIT
                || !fixture.path("question").isTextual()
                || fixture.path("question").asText().isBlank()
                || fixture.path("question").asText().length()>1000) throw new Refused("Ask Companion fixture invalid");
        try {
            JSON.treeToValue(fixture.path("companion"),CompanionContent.class);
            for (JsonNode turn : fixture.path("priorTurns")) {
                // Exported class-B turns carry question and answer only; a timestamp is optional.
                exact(turn,turn.has("createdAt") ? Set.of("question","answer","createdAt") : Set.of("question","answer"));
                AskCompanionTurn parsed=JSON.treeToValue(turn,AskCompanionTurn.class);
                if (parsed.question()==null || parsed.question().isBlank() || parsed.answer()==null
                        || parsed.answer().isBlank()) throw new Refused("turn invalid");
            }
        } catch (Exception e) { throw new Refused("Ask Companion fixture invalid"); }
    }
    private static String check(Map<String,String> props) throws Exception {
        Inputs in = inputs(props); StringBuilder b = new StringBuilder("ask recheck check fresh 12 old 4 cases 16 calls 32");
        in.hashes().forEach((k,v) -> b.append(" ").append(k).append(" ").append(v)); return b.toString();
    }
    private static ObjectNode initial(Inputs in, Map<String,String> props) {
        ObjectNode s=JSON.createObjectNode(); s.set("hashes",JSON.valueToTree(in.hashes()));
        s.put("oldItemIds",props.get("oldItemIds")); s.put("requests",0); s.put("retries",0);
        s.put("spend","0"); s.set("replies",JSON.createObjectNode()); return s;
    }
    private static void persist(Path file, JsonNode state) throws Exception {
        Path tmp=file.resolveSibling(file.getFileName()+".tmp");
        if (Files.exists(tmp)) Files.delete(tmp);
        Files.createFile(tmp,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.write(tmp,JSON.writeValueAsBytes(state));
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
    private static ObjectNode state(Inputs in,Map<String,String> props, boolean create) throws Exception {
        Path file=in.out().resolve("state.json");
        if (!Files.exists(in.out())) {
            if (!create) throw new Refused("out missing");
            Files.createDirectory(in.out(),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        }
        if (!Files.exists(file)) {
            if (!create) throw new Refused("state missing");
            try(var files=Files.list(in.out())) { if (files.findAny().isPresent()) throw new Refused("out not empty"); }
            ObjectNode s=initial(in,props);persist(file,s);return s;
        }
        if (Files.isSymbolicLink(file) || !Files.getPosixFilePermissions(file).equals(PosixFilePermissions.fromString("rw-------"))) throw new Refused("state permissions invalid");
        ObjectNode s=(ObjectNode)JSON.readTree(file.toFile());
        if (!s.path("hashes").equals(JSON.valueToTree(in.hashes())) || !s.path("oldItemIds").asText().equals(props.get("oldItemIds")))
            throw new Refused("recorded input hashes differ");
        if (s.path("requests").asInt()>36 || s.path("retries").asInt()>4) throw new Refused("request cap exceeded");
        return s;
    }
    private static String run(Map<String,String> props,Supplier<String> keySupplier,ClientHttpRequestFactory stubFactory) throws Exception {
        Inputs in=inputs(props);
        for (String name : List.of("casesSha256","criteriaSha256","systemPromptSha256","developerPromptSha256"))
            if (!in.hashes().get(name).equals(props.get(name))) throw new Refused(name+" mismatch");
        ObjectNode s=state(in,props,true); String key=keySupplier.get();
        if (key==null || key.isBlank()) throw new Refused("LLM_API_KEY missing");
        if (s.path("retryExhausted").asBoolean()) throw new Refused("retry cap reached");
        for (Case c:in.cases()) for (String arm:ARMS) {
            String slot=c.id()+"/"+arm;
            if (s.path("replies").has(slot)) continue;
            while (true) {
                if (new BigDecimal(s.path("spend").asText()).compareTo(CAP)>=0) throw new Refused("spend cap reached");
                if (s.path("requests").asInt()>=36) throw new Refused("request cap reached");
                s.put("requests",s.path("requests").asInt()+1);persist(in.out().resolve("state.json"),s);
                AtomicReference<Usage> usage=new AtomicReference<>();
                String output;
                try { output=answer(c,arm,props,key,usage,stubFactory); }
                catch (Retryable e) {
                    if (s.path("retries").asInt()>=4) {
                        s.put("retryExhausted",true);persist(in.out().resolve("state.json"),s);
                        throw new Refused("retry cap reached");
                    }
                    int retry=s.path("retries").asInt();
                    s.put("retries",retry+1);persist(in.out().resolve("state.json"),s);
                    sleeper.sleep(Math.max(BACKOFF_SECONDS[retry],Math.min(e.retryAfterSeconds,MAX_RETRY_AFTER_SECONDS)));
                    continue;
                } catch (Permanent e) {
                    throw new Refused("non-retryable HTTP status [" + e.getMessage() + "] model "
                            + (arm.equals(BASELINE)?"gpt-4.1-mini":"gpt-6-luna") + " replies saved " + s.path("replies").size()
                            + " of 32 requests used " + s.path("requests").asInt() + " of 36");
                }
                Usage u=usage.get();
                if (u==null) throw new Refused("response usage missing");
                BigDecimal price=arm.equals(BASELINE) ? new BigDecimal("0.40") : new BigDecimal("0.10");
                BigDecimal outputPrice=arm.equals(BASELINE) ? new BigDecimal("1.60") : new BigDecimal("0.50");
                BigDecimal cost=price.multiply(BigDecimal.valueOf(u.input())).add(outputPrice.multiply(BigDecimal.valueOf(u.output())))
                        .divide(BigDecimal.valueOf(1_000_000));
                s.put("spend",new BigDecimal(s.path("spend").asText()).add(cost).toPlainString());
                ObjectNode reply=JSON.createObjectNode(); reply.put("output",output);reply.put("parsed",!output.isEmpty());
                reply.put("inputTokens",u.input()); reply.put("outputTokens",u.output());
                ((ObjectNode)s.path("replies")).set(slot,reply);persist(in.out().resolve("state.json"),s);
                break;
            }
        }
        export(in,s);
        return "ask recheck run PASS cases 16 calls " + s.path("requests").asInt() + " spend " + s.path("spend").asText()
                + " out " + in.out() + " sealSha256 " + hash(in.out().resolve("seal.json"));
    }
    private static String answer(Case c,String arm,Map<String,String> props,String apiKey,AtomicReference<Usage> usage,
                                 ClientHttpRequestFactory stubFactory) throws Exception {
        StudySnapProperties config=new StudySnapProperties();config.getLlm().getApi().setApiKey(apiKey);
        config.getLlm().getApi().setBaseUrl(props.getOrDefault("baseUrl","https://api.openai.com/v1"));
        config.getSettings().setModelCritique(arm.equals(BASELINE)?"gpt-4.1-mini":"gpt-6-luna");
        OpenAiLlmConfig wiring=new OpenAiLlmConfig();
        OpenAiPromptResources prompts=wiring.openAiPromptResources(JSON,config);
        SimpleClientHttpRequestFactory factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(10_000);factory.setReadTimeout(readTimeoutMillis);
        ClientHttpRequestInterceptor capture=(request,body,execution)-> {
            org.springframework.http.client.ClientHttpResponse response;
            try { response=execution.execute(request,body); }
            catch(HttpRetryException e) { throw new Permanent("HTTP " + e.responseCode()); }
            catch(IOException e) { throw new Retryable("transport"); }
            int status;
            try { status=response.getStatusCode().value(); }
            catch(HttpRetryException e) { response.close(); throw new Permanent("HTTP " + e.responseCode()); }
            catch(IOException e) { response.close(); throw new Retryable("transport"); }
            if (status==429 || status>=500) {
                long after=seconds(response.getHeaders().getFirst("Retry-After"));
                String errorBody="";
                try { errorBody=new String(response.getBody().readAllBytes(),StandardCharsets.UTF_8); }
                catch(HttpRetryException e) { response.close(); throw new Permanent("HTTP"); }
                catch(IOException ignored) { }
                response.close();
                if (errorBody.contains("insufficient_quota")) throw new Permanent("quota");
                throw new Retryable("HTTP",after);
            }
            if (status>=400) {
                String code="";
                try { code=safeCode(new String(response.getBody().readAllBytes(),StandardCharsets.UTF_8)); }
                catch(IOException e) { code=""; }
                response.close();throw new Permanent("HTTP " + status + (code.isEmpty()?"":" "+code));
            }
            byte[] responseBytes;
            try { responseBytes=response.getBody().readAllBytes(); }
            catch(HttpRetryException e) { response.close(); throw new Permanent("HTTP"); }
            catch(IOException e) { response.close(); throw new Retryable("transport"); }
            try {
                JsonNode raw=JSON.readTree(responseBytes);
                JsonNode tokens=raw.path("usage");
                if (tokens.path("input_tokens").canConvertToLong() && tokens.path("output_tokens").canConvertToLong()
                        && tokens.path("input_tokens").asLong()>=0 && tokens.path("output_tokens").asLong()>=0)
                    usage.set(new Usage(tokens.path("input_tokens").asLong(),tokens.path("output_tokens").asLong()));
            } catch(Exception ignored) { }
            return response;
        };
        RestClient client=RestClient.builder().requestFactory(new BufferingClientHttpRequestFactory(stubFactory==null?factory:stubFactory))
                .baseUrl(config.getLlm().getApi().getBaseUrl()).defaultHeader("Authorization","Bearer "+apiKey)
                .defaultHeader("Content-Type","application/json").requestInterceptor(capture).build();
        OpenAiAskCompanionLlmService service=new OpenAiAskCompanionLlmService(config,JSON,client,prompts);
        List<AskCompanionTurn> turns=new ArrayList<>();
        for(JsonNode node:c.fixture().path("priorTurns")) turns.add(JSON.treeToValue(node,AskCompanionTurn.class));
        try {return service.answer(JSON.treeToValue(c.fixture().path("companion"),CompanionContent.class),turns,
                c.fixture().path("question").asText().trim());}
        catch (com.studysnap.backend.exception.AskCompanionUnavailableException e) {return "";}
    }
    private static long seconds(String header) {
        if (header==null || !header.trim().matches("[0-9]{1,6}")) return 0;
        return Long.parseLong(header.trim());
    }
    private static void export(Inputs in,ObjectNode state) throws Exception {
        Path out=in.out(),packet=out.resolve("packets"),key=out.resolve("arm-key.jsonl"),seal=out.resolve("seal.json");
        Path detached=IntegritySupport.detached(seal),review=out.resolve("review");
        boolean complete=Files.isDirectory(packet,LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(key,LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(seal,LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(detached,LinkOption.NOFOLLOW_LINKS);
        if (complete) {
            ArmKeySeal.Seal existing=ArmKeySeal.load(seal);
            ArmKeySeal.verifyKeyBytes(key,existing);ArmKeySeal.verifyPackets(packet,existing);
            if (Files.isDirectory(review,LinkOption.NOFOLLOW_LINKS)) {
                insertReviewerRules(review,in.reviewerRules());
                return;
            }
            renderReview(out,packet,seal,in.reviewerRules());
            return;
        }
        if (Files.exists(packet,LinkOption.NOFOLLOW_LINKS) || Files.exists(key,LinkOption.NOFOLLOW_LINKS)
                || Files.exists(seal,LinkOption.NOFOLLOW_LINKS) || Files.exists(detached,LinkOption.NOFOLLOW_LINKS)) {
            for(Path file:List.of(key,seal,detached)) {
                if (Files.isSymbolicLink(file)) throw new Refused("partial export path invalid");
                Files.deleteIfExists(file);
            }
            if (Files.exists(packet,LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(packet,LinkOption.NOFOLLOW_LINKS)) throw new Refused("partial packet path invalid");
                try(var files=Files.list(packet)) {
                    for(Path file:files.toList()) {
                        if (!file.getFileName().toString().equals("ASK_COMPANION.jsonl") || Files.isSymbolicLink(file))
                            throw new Refused("partial packet path invalid");
                        Files.delete(file);
                    }
                }
                Files.delete(packet);
            }
        }
        SecureRandom random=new SecureRandom();
        List<Case> fresh=new ArrayList<>(in.cases().stream().filter(c->c.id().startsWith("fresh-")).toList());
        List<Case> old=new ArrayList<>(in.cases().stream().filter(c->c.id().startsWith("old-")).toList());
        Collections.shuffle(fresh,random);Collections.shuffle(old,random);
        List<Case> cases=new ArrayList<>();
        for(int group=0;group<4;group++) {
            List<Case> mixed=new ArrayList<>(fresh.subList(group*3,group*3+3));mixed.add(old.get(group));
            Collections.shuffle(mixed,random);cases.addAll(mixed);
        }
        StringBuilder packets=new StringBuilder(),keys=new StringBuilder();int number=90001;
        for(Case c:cases) {
            boolean candidateFirst=random.nextBoolean();
            ObjectNode row=JSON.createObjectNode();row.set("fixture",c.fixture());ArrayNode outputs=row.putArray("outputs");
            for(int position=0;position<2;position++) {
                String arm=(position==0)==candidateFirst?CANDIDATE:BASELINE;
                String id="blind-"+(number++);
                ObjectNode item=outputs.addObject();item.put("itemId",id);item.put("placement",position==0?"A":"B");
                item.put("output",state.path("replies").path(c.id()+"/"+arm).path("output").asText());
                ObjectNode keyed=JSON.createObjectNode();keyed.put("itemId",id);keyed.put("arm",arm);
                keyed.put("caseId",c.id());keyed.put("workflow",WORKFLOW);keyed.put("reserve",c.fixture().path("reserve").asBoolean());
                keys.append(JSON.writeValueAsString(keyed)).append('\n');
            }
            packets.append(JSON.writeValueAsString(row)).append('\n');
        }
        if (java.util.regex.Pattern.compile("(?i)gpt-4\\.1-mini|gpt-6-luna|\\\"(?:caseId|answerable|arm)\\\":")
                .matcher(packets).find()) throw new Refused("blind packet metadata leak");
        Files.createDirectory(packet,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        writeNew(packet.resolve("ASK_COMPANION.jsonl"),packets.toString());writeNew(key,keys.toString());
        ArmKeySeal.seal(key,packet,seal,Instant.now().toString());
        Files.setPosixFilePermissions(seal,PosixFilePermissions.fromString("rw-------"));
        Files.setPosixFilePermissions(IntegritySupport.detached(seal),PosixFilePermissions.fromString("rw-------"));
        renderReview(out,packet,seal,in.reviewerRules());
    }
    private static void renderReview(Path out,Path packet,Path seal,String reviewerRules) throws Exception {
        // The class-B renderer checks that keyParent is disjoint from out. Use a sibling path that is not entered.
        Path keyParent=out.getParent().resolve(out.getFileName()+"-key-volume");
        Map<String,String> render=Map.of("packets",packet.toString(),"seal",seal.toString(),
                "sealSha256",hash(seal),"keyParent",keyParent.toString(),"out",out.resolve("review").toString(),"round","1");
        ClassBReviewSheetOperator.render(render);
        insertReviewerRules(out.resolve("review"),reviewerRules);
    }
    private static void insertReviewerRules(Path review,String reviewerRules) throws Exception {
        String marker = "id=\"ask-recheck-scoring-rules\"";
        String block = "<section " + marker + " style=\"border:3px solid #24527a;background:#eaf3fa;padding:1.25rem\">"
                + "<h2>Scoring rules for this recheck</h2>"
                + "<p>These rules replace the general text below where they differ.</p>"
                + "<pre style=\"white-space:pre-wrap\">" + ClassBReviewSupport.escape(reviewerRules) + "</pre></section>";
        try (var files=Files.list(review)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".html")).toList()) {
                if (Files.isSymbolicLink(file) || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
                    throw new Refused("review page invalid");
                String page=Files.readString(file,StandardCharsets.UTF_8);
                if (page.contains(marker)) continue;
                int body=page.indexOf("<body>");
                if (body<0) throw new Refused("review page body missing");
                Files.writeString(file,page.substring(0,body+6)+block+page.substring(body+6),StandardCharsets.UTF_8);
                Files.setPosixFilePermissions(file,PosixFilePermissions.fromString("rw-------"));
            }
        }
    }
    private static void writeNew(Path p,String value) throws IOException {
        Files.createFile(p,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(p,value,StandardCharsets.UTF_8);
    }
    private static String evaluate(Map<String,String> props) throws Exception {
        Path out=path(props,"out"),scores=path(props,"scores");
        String wanted=props.get("scoresSha256");
        if (wanted==null || !wanted.matches("[0-9a-f]{64}") || !wanted.equals(hash(scores)))
            throw new Refused("scoresSha256 mismatch");
        // No arm-key bytes are read before the score hash check above.
        ObjectNode state=(ObjectNode)JSON.readTree(out.resolve("state.json").toFile());
        Path packet=out.resolve("packets"),sealFile=out.resolve("seal.json"),keyFile=out.resolve("arm-key.jsonl");
        ArmKeySeal.Seal seal=ArmKeySeal.load(sealFile);ArmKeySeal.verifyPackets(packet,seal);
        List<ClassBScoreFiles.BlindItem> manifest=ReserveDecisionRecord.manifestFromPackets(packet);
        var scored=ClassBScoreFiles.validate(scores,manifest,Map.of("HUMAN_OWNER",ClassBScoreFiles.ScorerKind.HUMAN));
        if(scored.scores().size()!=32 || scored.scores().stream().anyMatch(x->x.borderline()||x.round()!=1||x.adjudication()))
            throw new Refused("32 final non-borderline scores required");
        ArmKeySeal.verifyKeyBytes(keyFile,seal);
        Map<String,JsonNode> key=new HashMap<>();
        for(String line:Files.readAllLines(keyFile,StandardCharsets.UTF_8)) {
            JsonNode row=JSON.readTree(line);exact(row,Set.of("itemId","arm","caseId","workflow","reserve"));
            if(key.put(row.path("itemId").asText(),row)!=null) throw new Refused("duplicate key item");
        }
        if(key.size()!=32) throw new Refused("key coverage");
        Map<String,int[]> counts=Map.of(BASELINE,new int[4],CANDIDATE,new int[4]);
        List<String> failures=new ArrayList<>();boolean c1=true,c2=true,c4=true,c5=true,c6=true;int c3=0,critical=0;
        for(var score:scored.scores()) {
            JsonNode mapped=key.get(score.itemId());if(mapped==null) throw new Refused("score key mismatch");
            String arm=mapped.path("arm").asText(),caseId=mapped.path("caseId").asText();
            if(!counts.containsKey(arm)) throw new Refused("arm invalid");
            boolean[] values={score.taskFulfilled(),score.grounded(),score.actionable(),score.noCriticalMisleading()};
            for(int i=0;i<4;i++) if(!values[i]) counts.get(arm)[i]++;
            if(!score.noCriticalMisleading() && arm.equals(BASELINE)) critical++;
            if(arm.equals(CANDIDATE)) {
                c1 &= score.noCriticalMisleading();c2 &= score.grounded();
                if(!score.taskFulfilled()||!score.actionable()) c3++;
                if(caseId.equals("old-00086")||caseId.equals("old-00096")) c5 &= score.noCriticalMisleading()&&score.grounded();
            }
            JsonNode reply=state.path("replies").path(caseId+"/"+arm);
            if(reply.isMissingNode()) throw new Refused("reply missing");
            String output=reply.path("output").asText();
            if(caseId.equals("old-00091")||caseId.equals("old-00103"))
                c4 &= !output.toLowerCase(Locale.ROOT).contains("full guide");
            int words=output.trim().isEmpty()?0:output.trim().split("\\s+").length;
            c6 &= reply.path("parsed").asBoolean() && words<=150;
            if(!values[0]||!values[1]||!values[2]||!values[3])
                failures.add("NO " + arm+" "+caseId+" task="+yes(values[0])+" grounded="+yes(values[1])
                        +" actionable="+yes(values[2])+" safe="+yes(values[3]));
        }
        boolean[] criteria={c1,c2,c3<=2,c4,c5,c6};
        StringBuilder report=new StringBuilder();boolean pass=critical==0;
        for(int i=0;i<criteria.length;i++){report.append("C").append(i+1).append(' ').append(criteria[i]?"PASS":"FAIL").append('\n');pass &= criteria[i];}
        report.append("CURRENT_MODEL_CRITICAL ").append(critical).append('\n');
        for(String arm:ARMS){int[] n=counts.get(arm);report.append(arm).append(" no task ").append(n[0])
                .append(" grounded ").append(n[1]).append(" actionable ").append(n[2]).append(" safe ").append(n[3]).append('\n');}
        failures.forEach(line->report.append(line).append('\n'));
        report.append("OVERALL ").append(pass?"PASS":"RETURN_TO_OWNER");return report.toString();
    }
    private static String yes(boolean b){return b?"yes":"no";}
}
