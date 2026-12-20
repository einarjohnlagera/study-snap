package com.studysnap.backend.benchmark;

import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.CompanionMentorTip;
import com.studysnap.backend.dto.CompanionSection;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.service.model.CompanionGenerationContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic exporter-backed fixture shared by the three logic tests. */
class ClassBReviewSupportLogicTest {
    @TempDir Path temp;
    record Rig(Path packets, Path seal, String digest, Path volume, Path keyFile,
               ClassBBlindPacketExport.Export export, Path root) {
        java.util.Map<String,String> props(Path out,String round) {
            return java.util.Map.of("packets",packets.toString(),"seal",seal.toString(),
                    "sealSha256",digest,"keyParent",volume.toString(),"out",out.toString(),"round",round);
        }
    }
    static Rig rig(Path root,boolean reserve) throws Exception {
        List<ClassBCaseManifest.Case> fixtures=new ArrayList<>();
        for(int i=0;i<3;i++) fixtures.add(new ClassBCaseManifest.Case("tip-"+i,
                ClassBCaseManifest.Workflow.STUDY_TIP,"hidden-stratum-"+i,reserve,
                LearnerLevel.COLLEGE,List.of(new QuickReviewIncorrectQuestionRequest(
                        "Missed <script> & quote ' \" "+i,"Answer "+i,"Explanation "+i)),
                null,null,null,null,null,null,null,null));
        var context=new CompanionGenerationContext("Collection & <script>","Description", "Program",List.of(),
                List.of(new CompanionGenerationContext.CompanionContextItem("Note ' \"","Source & <script>")));
        fixtures.add(new ClassBCaseManifest.Case("collection",ClassBCaseManifest.Workflow.COLLECTION_COMPANION,
                "hidden-collection",reserve,null,null,List.of(CompanionSection.OVERVIEW),context,
                null,null,null,null,null,null));
        var companion=new CompanionContent("Overview & <script>","Strategy ' \"","Mistakes","Resources",List.of(),
                List.of(new CompanionMentorTip(null,"Tip","Body",null,null)));
        fixtures.add(new ClassBCaseManifest.Case("ask",ClassBCaseManifest.Workflow.ASK_COMPANION,
                "turns=0|question=not-answerable",reserve,null,null,null,null,companion,List.of(),
                "Question & <script> ' \"?",false,null,null));
        var question=new ClassBCaseManifest.Question("Interview & <script>?",List.of("A ' \"","B & <script>","C","D"),
                0,"Concept","Explanation");
        fixtures.add(new ClassBCaseManifest.Case("interview",ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE,
                "hidden-interview",reserve,null,null,null,null,null,null,null,null,question,1));
        List<ClassBBlindPacketExport.Output> outputs=new ArrayList<>();
        for(var fixture:fixtures) {
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),ClassBScoreAggregator.Arm.BASELINE,
                    "Answer one & <script> ' \" for "+fixture.fixtureId()));
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),ClassBScoreAggregator.Arm.CANDIDATE,
                    "Answer two & <script> ' \" for "+fixture.fixtureId()));
        }
        Path packets=root.resolve("packets"),volume=root.resolve("volume"),keyFile=volume.resolve("synthetic.jsonl");
        var export=ClassBBlindPacketExport.export(fixtures,outputs,packets,keyFile,182L);
        Path seal=root.resolve("seal.json");
        ArmKeySeal.seal(keyFile,packets,seal,"2026-12-20T00:00:00Z");
        return new Rig(packets,seal,FreezeRecord.sha256(seal),volume,keyFile,export,root);
    }
    @Test void exporterSealAndManifestKeepTwoItemsPerPair() throws Exception {
        Rig r=rig(temp,false);
        var loaded=ClassBReviewSupport.packets(r.packets(),r.seal(),r.digest());
        assertThat(loaded.pairs()).hasSize(6);
        assertThat(loaded.items()).hasSize(12);
        assertThat(loaded.manifest()).hasSize(12);
        assertThat(loaded.items().stream().map(ClassBReviewSupport.Item::placement).toList())
                .containsExactly("A","B","A","B","A","B","A","B","A","B","A","B");
    }
    @Test void sealDigestAndFileSetAreRefused() throws Exception {
        Rig r=rig(temp,false);
        assertThatThrownBy(() -> ClassBReviewSupport.packets(r.packets(),r.seal(),"0".repeat(64)))
                .isInstanceOf(ClassBReviewSupport.Refused.class);
        Files.writeString(r.packets().resolve("extra.txt"),"sentinel");
        assertThatThrownBy(() -> ClassBReviewSupport.packets(r.packets(),r.seal(),r.digest()))
                .isInstanceOf(ClassBReviewSupport.Refused.class).hasMessageNotContaining("sentinel");
    }
    @Test void escapingCoversAllFiveCharacters() {
        assertThat(ClassBReviewSupport.escape("&<>\"'"))
                .isEqualTo("&amp;&lt;&gt;&quot;&#39;");
    }
}
