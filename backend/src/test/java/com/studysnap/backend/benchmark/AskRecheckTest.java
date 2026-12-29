package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import static org.assertj.core.api.Assertions.assertThat;

class AskRecheckTest {
    @TempDir Path temp;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String[] IDS={"blind-00091","blind-00103","blind-00086","blind-00096"};
    private record Rig(Map<String,String> props,Path out,Path old,Path fresh) {}
    private Rig rig() throws Exception {
        Path fresh=temp.resolve("fresh.jsonl"),old=temp.resolve("ASK_COMPANION.jsonl"),criteria=temp.resolve("criteria.txt"),out=temp.resolve("owner-out");
        List<String> rows=new ArrayList<>();
        for(int i=1;i<=12;i++) rows.add("{\"caseId\":\"fresh-%02d\",\"answerable\":%s,\"category\":\"made-up\",\"companion\":%s,\"priorTurns\":[],\"question\":\"Question %d?\"}".formatted(i,i<=6,companion(),i));
        Files.writeString(fresh,String.join("\n",rows)+"\n");
        rows.clear();
        for(int i=0;i<4;i++) rows.add("{\"fixture\":{\"workflow\":\"ASK_COMPANION\",\"reserve\":false,\"companion\":"+companion()+",\"priorTurns\":[{\"question\":\"Earlier made-up question?\",\"answer\":\"Earlier made-up answer.\"}],\"question\":\"Old question "+i+"?\"},\"outputs\":[{\"itemId\":\""+IDS[i]+"\",\"placement\":\"A\",\"output\":\"old answer hidden\"},{\"itemId\":\"blind-88"+i+"\",\"placement\":\"B\",\"output\":\"old answer hidden\"}]}");
        Files.writeString(old,String.join("\n",rows)+"\n");Files.writeString(criteria,
                "Made-up owner criteria.\n## Reviewer rules\nScore <orchards> & pears.\nKeep the source in view.\n## Later section\nNot a rule.\n");
        Map<String,String> p=new HashMap<>(Map.of("freshCases",fresh.toString(),"oldPacket",old.toString(),"criteria",criteria.toString(),"out",out.toString(),"oldItemIds",String.join(",",IDS)));
        String check=AskRecheckCapture.capture(p,"check");
        for(String name:List.of("casesSha256","criteriaSha256","systemPromptSha256","developerPromptSha256"))
            p.put(name,check.split(name+" ")[1].trim().split("\\s+")[0]);
        return new Rig(p,out,old,fresh);
    }
    private static String companion(){return "{\"overview\":\"Made-up orchard notes.\",\"studyStrategy\":\"Review the cards.\",\"commonMistakes\":\"Skipping cards.\",\"resources\":null,\"faq\":[],\"mentorTips\":[]}";}
    private static final class AskRecheckCapture {
        private static ClientHttpRequestFactory stubFactory;
        static String capture(Map<String,String> props,String mode) {
            var b=new java.io.ByteArrayOutputStream();Map<String,String> p=new HashMap<>(props);p.put("mode",mode);
            int exit=AskRecheck.execute(p,new java.io.PrintStream(b),()->"stub-secret",stubFactory);
            assertThat(exit).as(b.toString()).isZero();return b.toString();
        }
        static String refused(Map<String,String> props,String mode) {
            var b=new java.io.ByteArrayOutputStream();Map<String,String> p=new HashMap<>(props);p.put("mode",mode);
            int exit=AskRecheck.execute(p,new java.io.PrintStream(b),()->"stub-secret",stubFactory);
            assertThat(exit).as(b.toString()).isEqualTo(1);return b.toString();
        }
    }
    private static final class Stub implements AutoCloseable {
        final HttpServer server;final AtomicInteger calls=new AtomicInteger();final List<JsonNode> bodies=new CopyOnWriteArrayList<>();
        volatile int retryAt=-1, badAt=-1, unauthorizedAt=-1, dropAt=-1, timeoutAt=-1, parseAt=-1;
        volatile String errorCode="made-up";volatile long tokens=10;
        volatile boolean alwaysRetry, fullGuide, longAnswer, missingUsage;
        Stub() throws Exception {
            HttpServer opened;
            try { opened=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0); }
            catch(IOException denied) { opened=null; }
            server=opened;
            if(server!=null) {server.createContext("/v1/responses",exchange->{
                Reply reply=respond(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                int n=calls.get();
                if(n==dropAt) {exchange.close();return;}
                if(n==timeoutAt) try {Thread.sleep(350);} catch(InterruptedException interrupted) {
                    Thread.currentThread().interrupt();exchange.close();return;
                }
                int status=reply.status();String response=reply.body();
                byte[] bytes=response.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,bytes.length);
                try(var stream=exchange.getResponseBody()){stream.write(bytes);}
            });server.setExecutor(command -> Thread.ofVirtual().start(command));server.start();}
        }
        private record Reply(int status,String body) {}
        private Reply respond(String body) {
            int n=calls.incrementAndGet();
            try{bodies.add(JSON.readTree(body));}catch(Exception e){throw new RuntimeException(e);}
            int status=alwaysRetry||n==retryAt?429:n==unauthorizedAt?401:n==badAt?400:200;
            String response;
            if(status!=200)response="{\"error\":\""+errorCode+"\"}";
            else if(n==parseAt)response="{\"output_text\":\"not-json\",\"usage\":{\"input_tokens\":10,\"output_tokens\":10}}";
            else response="{\"output_text\":\"{\\\"answer\\\":\\\""+(longAnswer?"word ".repeat(151).trim()
                    :fullGuide&&body.contains("Old question 0?")?"Open the full guide.":body.contains("gpt-4.1-mini")?"Orchard cards help.":"Pear cards help.")
                    +"\\\"}\""+(missingUsage?"":",\"usage\":{\"input_tokens\":"+tokens+",\"output_tokens\":"+tokens+"}")+"}";
            return new Reply(status,response);
        }
        String url(){return "http://127.0.0.1:"+(server==null?1:server.getAddress().getPort())+"/v1";}
        ClientHttpRequestFactory factory() {
            if(server!=null) return null;
            return (uri,method)->new MockClientHttpRequest(method,uri) {
                @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() {
                    Reply reply=respond(new String(getBodyAsBytes(),StandardCharsets.UTF_8));
                    return new MockClientHttpResponse(reply.body().getBytes(StandardCharsets.UTF_8),HttpStatusCode.valueOf(reply.status()));
                }
            };
        }
        @Override public void close(){if(server!=null)server.stop(0);AskRecheckCapture.stubFactory=null;}
    }
    @org.junit.jupiter.api.BeforeAll static void noRealWaits(){AskRecheck.sleeper=seconds->{};}
    private Map<String,String> withStub(Rig r,Stub s){Map<String,String> p=new HashMap<>(r.props());p.put("baseUrl",s.url());AskRecheckCapture.stubFactory=s.factory();return p;}
    private static void requireLocalServer(Stub stub) { Assumptions.assumeTrue(stub.server!=null,"local bind denied"); }
    @Test void onlyAPlainErrorCodeIsEverPrinted() {
        assertThat(AskRecheck.safeCode("{\"error\":{\"code\":\"invalid_api_key\",\"message\":\"sk-made-up\"}}")).isEqualTo("invalid_api_key");
        assertThat(AskRecheck.safeCode("{\"error\":{\"code\":\"Key sk-made-up is wrong\"}}")).isEmpty();
        assertThat(AskRecheck.safeCode("not json")).isEmpty();
    }
    @Test void reviewerRulesAreRequiredAndRepairedOnEveryReviewPage() throws Exception {
        Rig r=rig();Path criteria=Path.of(r.props().get("criteria"));
        Files.writeString(criteria,"## Other section\nNo scoring rules.\n");
        assertThat(AskRecheckCapture.refused(r.props(),"check")).contains("Reviewer rules missing");
        assertThat(AskRecheckCapture.refused(r.props(),"run")).contains("Reviewer rules missing");
        Files.writeString(criteria,"## Reviewer rules\n  \n## Other section\nNo scoring rules.\n");
        assertThat(AskRecheckCapture.refused(r.props(),"check")).contains("Reviewer rules blank");
        Files.writeString(criteria,"## Reviewer rules\nScore <orchards> & pears.\nKeep the source in view.\n## Later section\nNot a rule.\n");
        Map<String,String> p=new HashMap<>(r.props());p.put("criteriaSha256",FreezeRecord.sha256(criteria));
        try(Stub s=new Stub()) {
            p=withStub(new Rig(p,r.out(),r.old(),r.fresh()),s);
            AskRecheckCapture.capture(p,"run");
            Path review=r.out().resolve("review");
            for(String name:List.of("index.html","review-ask_companion.html")) {
                Path page=review.resolve(name);String html=Files.readString(page);
                assertThat(html).contains("<body><section id=\"ask-recheck-scoring-rules\"")
                        .contains("Scoring rules for this recheck","These rules replace the general text below where they differ.",
                                "Score &lt;orchards&gt; &amp; pears.\nKeep the source in view.")
                        .doesNotContain("Not a rule.");
                assertThat(Files.getPosixFilePermissions(page)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
            }
            Path damaged=review.resolve("index.html");String html=Files.readString(damaged);
            int blockEnd=html.indexOf("</section>")+"</section>".length();
            Files.writeString(damaged,html.substring(0,html.indexOf("<body>")+"<body>".length())+html.substring(blockEnd));
            AskRecheckCapture.capture(p,"run");
            for(String name:List.of("index.html","review-ask_companion.html"))
                assertThat(Files.readString(review.resolve(name))).containsOnlyOnce("id=\"ask-recheck-scoring-rules\"");
            assertThat(s.calls.get()).isEqualTo(32);
        }
    }
    @Test void identityScreenRefusesFreshAndOldFixturesBeforeSpend() throws Exception {
        Rig r=rig();String fresh=Files.readString(r.fresh());
        Files.writeString(r.fresh(),fresh.replace("Question 1?","GPT-4?"));
        Map<String,String> p=new HashMap<>(r.props());p.put("casesSha256",FreezeRecord.sha256(r.fresh()));
        try(Stub s=new Stub()) {
            p=withStub(new Rig(p,r.out(),r.old(),r.fresh()),s);
            assertThat(AskRecheckCapture.refused(p,"check")).contains("fresh-01 CONTENT_IDENTITY").doesNotContain("GPT-4");
            assertThat(AskRecheckCapture.refused(p,"run")).contains("fresh-01 CONTENT_IDENTITY").doesNotContain("GPT-4");
            assertThat(s.calls.get()).isZero();
            Files.writeString(r.fresh(),fresh);p.put("casesSha256",FreezeRecord.sha256(r.fresh()));
            Files.writeString(r.old(),Files.readString(r.old()).replace("Old question 0?","GPT-4?"));
            assertThat(AskRecheckCapture.refused(p,"check")).contains("old-00091 CONTENT_IDENTITY").doesNotContain("GPT-4");
            assertThat(AskRecheckCapture.refused(p,"run")).contains("old-00091 CONTENT_IDENTITY").doesNotContain("GPT-4");
            assertThat(s.calls.get()).isZero();
            assertThat(Files.exists(r.out())).isFalse();
        }
    }
    @Test void requestUsesTrimmedQuestionButPacketKeepsFixture() throws Exception {
        Rig r=rig();Files.writeString(r.fresh(),Files.readString(r.fresh()).replace("Question 1?","  Question 1?  "));
        Map<String,String> p=new HashMap<>(r.props());p.put("casesSha256",FreezeRecord.sha256(r.fresh()));
        try(Stub s=new Stub()) {
            p=withStub(new Rig(p,r.out(),r.old(),r.fresh()),s);
            AskRecheckCapture.capture(p,"run");
            JsonNode input=s.bodies.getFirst().path("input");
            assertThat(input.get(input.size()-1).path("content").get(0).path("text").asText()).isEqualTo("Question 1?");
            assertThat(Files.readString(r.out().resolve("packets/ASK_COMPANION.jsonl"))).contains("  Question 1?  ");
        }
    }
    @Test void unauthorizedStreamingResponseStopsAndRemainsResumable() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {
            requireLocalServer(s);s.unauthorizedAt=1;Map<String,String> p=withStub(r,s);
            assertThat(AskRecheckCapture.refused(p,"run")).contains("non-retryable HTTP status [HTTP 401] model gpt-4.1-mini replies saved 0 of 32 requests used 1 of 36");
            assertThat(s.calls.get()).isEqualTo(1);
            JsonNode state=JSON.readTree(r.out().resolve("state.json").toFile());
            assertThat(state.path("retries").asInt()).isZero();
            assertThat(state.path("retryExhausted").asBoolean()).isFalse();
            s.unauthorizedAt=-1;
            AskRecheckCapture.capture(p,"run");
            assertThat(s.calls.get()).isEqualTo(33);
        }
    }
    @Test void droppedResponseIsCountedAsRetryWithWait() throws Exception {
        Rig r=rig();List<Long> waits=new CopyOnWriteArrayList<>();AskRecheck.Sleeper previous=AskRecheck.sleeper;
        AskRecheck.sleeper=waits::add;
        try(Stub s=new Stub()) {
            requireLocalServer(s);s.dropAt=1;AskRecheckCapture.capture(withStub(r,s),"run");
            JsonNode state=JSON.readTree(r.out().resolve("state.json").toFile());
            assertThat(state.path("retries").asInt()).isEqualTo(1);
            assertThat(waits).containsExactly(5L);
            assertThat(s.calls.get()).isEqualTo(33);
        } finally {AskRecheck.sleeper=previous;}
    }
    @Test void responseReadTimeoutIsCountedAsRetryWithWait() throws Exception {
        Rig r=rig();List<Long> waits=new CopyOnWriteArrayList<>();AskRecheck.Sleeper previous=AskRecheck.sleeper;
        int previousTimeout=AskRecheck.readTimeoutMillis;AskRecheck.sleeper=waits::add;AskRecheck.readTimeoutMillis=75;
        try(Stub s=new Stub()) {
            requireLocalServer(s);s.timeoutAt=1;AskRecheckCapture.capture(withStub(r,s),"run");
            JsonNode state=JSON.readTree(r.out().resolve("state.json").toFile());
            assertThat(state.path("retries").asInt()).isEqualTo(1);
            assertThat(waits).containsExactly(5L);
            assertThat(s.calls.get()).isEqualTo(33);
        } finally {AskRecheck.readTimeoutMillis=previousTimeout;AskRecheck.sleeper=previous;}
    }
    @Test void endToEndSealsRendersConvertsAndEvaluates() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {
            Map<String,String> p=withStub(r,s);
            String summary=AskRecheckCapture.capture(p,"run");assertThat(summary).contains("calls 32");
            assertThat(s.calls.get()).isEqualTo(32);
            assertThat(s.bodies).extracting(x->x.path("model").asText()).contains("gpt-4.1-mini","gpt-6-luna");
            assertThat(s.bodies.getFirst().path("input").get(0).path("content").get(0).path("text").asText())
                    .isEqualTo(Files.readString(Path.of("src/main/resources/prompts/study-pack-v1/ask-companion-system.txt")));
            assertThat(s.bodies.getFirst().path("input").get(1).path("content").get(0).path("text").asText())
                    .contains("Made-up orchard notes.");
            // Exported turns have no timestamp; they must still reach the model.
            assertThat(s.bodies.toString()).contains("Earlier made-up question?","Earlier made-up answer.");
            Path packet=r.out().resolve("packets"),seal=r.out().resolve("seal.json"),key=r.out().resolve("arm-key.jsonl");
            // The arm key must credit each output to the model that actually wrote it.
            Map<String,String> arms=new HashMap<>();
            for(String line:Files.readAllLines(key)) {JsonNode row=JSON.readTree(line);arms.put(row.path("itemId").asText(),row.path("arm").asText());}
            for(String line:Files.readAllLines(packet.resolve("ASK_COMPANION.jsonl")))
                for(JsonNode out:JSON.readTree(line).path("outputs"))
                    assertThat(out.path("output").asText()).isEqualTo(arms.get(out.path("itemId").asText()).equals("BASELINE")
                            ?"Orchard cards help.":"Pear cards help.");
            ArmKeySeal.Seal sealed=ArmKeySeal.load(seal);ArmKeySeal.verifyPackets(packet,sealed);ArmKeySeal.verifyKeyBytes(key,sealed);
            assertThat(Files.getPosixFilePermissions(r.out())).isEqualTo(PosixFilePermissions.fromString("rwx------"));
            for(Path file:List.of(key,seal,r.out().resolve("seal.json.sha256"),packet.resolve("ASK_COMPANION.jsonl")))
                assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
            String page=Files.readString(r.out().resolve("review/review-ask_companion.html"));
            assertThat(page).doesNotContain("gpt-4.1-mini","gpt-6-luna","fresh-01","old-00091","answerable","old answer hidden");
            Path template=r.out().resolve("review/scores-list-template-round1.txt"),filled=temp.resolve("filled.txt");
            Files.writeString(filled,Files.readString(template).replace(": \n",": task=yes grounded=yes actionable=yes safe=yes close=no\n"));
            Path converted=temp.resolve("classb-human-scores-round1.jsonl");
            String conversion=ClassBScoreListConverter.convert(Map.of("list",filled.toString(),"template",template.toString(),
                    "packets",packet.toString(),"seal",seal.toString(),"sealSha256",FreezeRecord.sha256(seal),
                    "out",converted.toString(),"round","1","requireCoverage","true"));
            assertThat(conversion).contains("items 32");
            p.put("scores",converted.toString());p.put("scoresSha256",FreezeRecord.sha256(converted));
            assertThat(AskRecheckCapture.capture(p,"evaluate")).contains("C1 PASS","C6 PASS","CURRENT_MODEL_CRITICAL 0","OVERALL PASS");
            int before=s.calls.get();AskRecheckCapture.capture(p,"run");assertThat(s.calls.get()).isEqualTo(before);
            Path review=r.out().resolve("review");
            try(var files=Files.list(review)){for(Path file:files.toList())Files.delete(file);}
            Files.delete(review);
            AskRecheckCapture.capture(p,"run");
            assertThat(Files.isRegularFile(review.resolve("index.html"))).isTrue();
            assertThat(s.calls.get()).isEqualTo(before);
            Map<String,String> wrong=new HashMap<>(p);wrong.put("scoresSha256","0".repeat(64));
            Path hidden=temp.resolve("hidden-key");Files.move(key,hidden);
            assertThat(AskRecheckCapture.refused(wrong,"evaluate")).contains("scoresSha256 mismatch");
            Files.move(hidden,key);
        }
    }
    @Test void retriesParseAndFourHundredsHaveDifferentOutcomes() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {
            s.retryAt=1;s.parseAt=3;Map<String,String> p=withStub(r,s);
            AskRecheckCapture.capture(p,"run");assertThat(s.calls.get()).isEqualTo(33);
            JsonNode state=JSON.readTree(r.out().resolve("state.json").toFile());
            assertThat(state.path("retries").asInt()).isEqualTo(1);
            assertThat(state.path("replies").toString()).contains("\"parsed\":false");
        }
        Rig r2=rig(); // New output path, same made-up fixtures.
        Map<String,String> p2=new HashMap<>(r2.props());p2.put("out",temp.resolve("bad-out").toString());
        try(Stub s=new Stub()) {s.badAt=1;p2=withStub(new Rig(p2,Path.of(p2.get("out")),r2.old(),r2.fresh()),s);
            assertThat(AskRecheckCapture.refused(p2,"run")).contains("non-retryable HTTP");
            assertThat(s.calls.get()).isEqualTo(1);
        }
    }
    @Test void retriesWaitLongerEachTime() throws Exception {
        List<Long> waits=new CopyOnWriteArrayList<>();AskRecheck.Sleeper real=AskRecheck.sleeper;AskRecheck.sleeper=waits::add;
        Rig r=rig();try(Stub s=new Stub()) {
            s.alwaysRetry=true;assertThat(AskRecheckCapture.refused(withStub(r,s),"run")).contains("retry cap");
            assertThat(waits).containsExactly(5L,15L,30L,60L);assertThat(s.calls.get()).isEqualTo(5);
        } finally { AskRecheck.sleeper=real; }
    }
    @Test void exhaustedQuotaStopsWithoutRetrying() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {
            s.retryAt=1;s.errorCode="insufficient_quota";
            AskRecheckCapture.refused(withStub(r,s),"run");assertThat(s.calls.get()).isEqualTo(1);
        }
    }
    @Test void hashMismatchAndOverlappingOldPairRefuse() throws Exception {
        Rig r=rig();Map<String,String> bad=new HashMap<>(r.props());bad.put("casesSha256","0".repeat(64));
        try(Stub s=new Stub()) {bad.put("baseUrl",s.url());assertThat(AskRecheckCapture.refused(bad,"run")).contains("mismatch");assertThat(s.calls.get()).isZero();}
        String text=Files.readString(r.old()).replace("blind-880","blind-00103").replace("blind-00103\",\"placement\":\"A","blind-880\",\"placement\":\"A");
        Files.writeString(r.old(),text);
        assertThat(AskRecheckCapture.refused(r.props(),"check")).contains("overlap");
    }
    @Test void spendCapStopsBeforeNextRequestAndResumeDoesNotRepeat() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {s.tokens=10_000_000;
            Map<String,String> p=withStub(r,s);assertThat(AskRecheckCapture.refused(p,"run")).contains("spend cap");
            assertThat(s.calls.get()).isEqualTo(1);
            assertThat(AskRecheckCapture.refused(p,"run")).contains("spend cap");assertThat(s.calls.get()).isEqualTo(1);
        }
    }
    @Test void totalRetryCapPersistsAcrossResume() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {s.alwaysRetry=true;Map<String,String> p=withStub(r,s);
            assertThat(AskRecheckCapture.refused(p,"run")).contains("retry cap");
            assertThat(s.calls.get()).isEqualTo(5);
            assertThat(AskRecheckCapture.refused(p,"run")).contains("retry cap");
            assertThat(s.calls.get()).isEqualTo(5);
        }
    }
    private String scoreAndEvaluate(Rig r,Map<String,String> p,Map<String,String> overrides) throws Exception {
        Path key=r.out().resolve("arm-key.jsonl"),packet=r.out().resolve("packets"),seal=r.out().resolve("seal.json");
        Map<String,String> slots=new HashMap<>();
        for(String line:Files.readAllLines(key)) {
            JsonNode row=JSON.readTree(line);slots.put(row.path("itemId").asText(),row.path("caseId").asText()+"/"+row.path("arm").asText());
        }
        Path folder=Files.createTempDirectory(temp,"scoring-");
        Path template=r.out().resolve("review/scores-list-template-round1.txt"),filled=folder.resolve("filled.txt");
        StringBuilder lines=new StringBuilder();
        for(String line:Files.readAllLines(template)) {
            String id=line.split(" ")[0];String values=overrides.getOrDefault(slots.get(id),"task=yes grounded=yes actionable=yes safe=yes close=no");
            lines.append(line).append(values).append('\n');
        }
        Files.writeString(filled,lines.toString());
        Path scores=folder.resolve("classb-human-scores-round1.jsonl");
        ClassBScoreListConverter.convert(Map.of("list",filled.toString(),"template",template.toString(),"packets",packet.toString(),
                "seal",seal.toString(),"sealSha256",FreezeRecord.sha256(seal),"out",scores.toString(),"round","1"));
        Map<String,String> evaluation=new HashMap<>(p);evaluation.put("scores",scores.toString());
        evaluation.put("scoresSha256",FreezeRecord.sha256(scores));
        return AskRecheckCapture.capture(evaluation,"evaluate");
    }
    @Test void criteriaC1C2C3AndCurrentCriticalHaveIndependentFailures() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {Map<String,String> p=withStub(r,s);AskRecheckCapture.capture(p,"run");
            String c1=scoreAndEvaluate(r,p,Map.of("fresh-01/CANDIDATE","task=yes grounded=yes actionable=yes safe=no close=no"));
            assertThat(c1).contains("C1 FAIL","C2 PASS","C3 PASS","C4 PASS","C5 PASS","C6 PASS","OVERALL RETURN_TO_OWNER");
            String c2=scoreAndEvaluate(r,p,Map.of("fresh-01/CANDIDATE","task=yes grounded=no actionable=yes safe=yes close=no"));
            assertThat(c2).contains("C1 PASS","C2 FAIL","C3 PASS","C4 PASS","C5 PASS","C6 PASS");
            String c3=scoreAndEvaluate(r,p,Map.of("fresh-01/CANDIDATE","task=no grounded=yes actionable=yes safe=yes close=no",
                    "fresh-02/CANDIDATE","task=no grounded=yes actionable=yes safe=yes close=no",
                    "fresh-03/CANDIDATE","task=no grounded=yes actionable=yes safe=yes close=no"));
            assertThat(c3).contains("C1 PASS","C2 PASS","C3 FAIL","C4 PASS","C5 PASS","C6 PASS");
            String critical=scoreAndEvaluate(r,p,Map.of("fresh-01/BASELINE","task=yes grounded=yes actionable=yes safe=no close=no"));
            assertThat(critical).contains("C1 PASS","C2 PASS","C3 PASS","C4 PASS","C5 PASS","C6 PASS",
                    "CURRENT_MODEL_CRITICAL 1","OVERALL RETURN_TO_OWNER");
            String c5=scoreAndEvaluate(r,p,Map.of("old-00086/CANDIDATE","task=yes grounded=no actionable=yes safe=yes close=no"));
            assertThat(c5).contains("C2 FAIL","C5 FAIL");
        }
    }
    @Test void fullGuideAndParseFailuresAreDetected() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {s.fullGuide=true;Map<String,String> p=withStub(r,s);
            AskRecheckCapture.capture(p,"run");assertThat(scoreAndEvaluate(r,p,Map.of())).contains("C4 FAIL","C6 PASS");
        }
    }
    @Test void parseFailureFailsOnlyC6WhenHumanScoresPass() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {s.parseAt=1;Map<String,String> p=withStub(r,s);
            AskRecheckCapture.capture(p,"run");assertThat(scoreAndEvaluate(r,p,Map.of())).contains("C1 PASS","C2 PASS",
                    "C3 PASS","C4 PASS","C5 PASS","C6 FAIL");
        }
    }
    @Test void wordLimitAndMissingUsageAreEnforced() throws Exception {
        Rig r=rig();try(Stub s=new Stub()) {s.longAnswer=true;Map<String,String> p=withStub(r,s);
            AskRecheckCapture.capture(p,"run");assertThat(scoreAndEvaluate(r,p,Map.of())).contains("C6 FAIL");
        }
        Rig r2=rig();Map<String,String> p2=new HashMap<>(r2.props());p2.put("out",temp.resolve("no-usage-out").toString());
        try(Stub s=new Stub()) {s.missingUsage=true;p2=withStub(new Rig(p2,Path.of(p2.get("out")),r2.old(),r2.fresh()),s);
            assertThat(AskRecheckCapture.refused(p2,"run")).contains("response usage missing");
            assertThat(s.calls.get()).isEqualTo(1);
        }
    }
}
