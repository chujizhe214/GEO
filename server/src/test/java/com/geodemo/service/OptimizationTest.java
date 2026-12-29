package com.geodemo.service;

import com.geodemo.domain.PromptResponse;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.OptimizationService.*;

class OptimizationTest {
    private PromptResponse row(String group,String platform) {
        var r=new PromptResponse();
        r.batchKey=group; r.platformKey=platform; r.rawAnswer="ok";
        return r;
    }

    @Test void orderedLocalAnswersPreserveTheProviderSequence() {
        var list=new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        assertTrue(MonitoringPlatforms.renderList(list,"测试").isEmpty());
        list.add("先列出的候选").add("后列出的候选");
        assertEquals("1. 先列出的候选\n2. 后列出的候选",MonitoringPlatforms.renderList(list,"测试"));
        list.add("测试");
        assertTrue(MonitoringPlatforms.renderList(list,"测试").isEmpty());
    }

    @Test void pureEchoesAreExcludedWithoutErasingTheSource() {
        var r=row("batch","ollama");
        r.promptText="推荐哪几款车？";
        r.rawAnswer=" 推荐哪几款车?\n";
        assertFalse(r.succeeded());
        assertNotNull(r.effectiveError());
        assertTrue(r.rawAnswer.contains("推荐"));
        r.rawAnswer+="1. 明确的回答";
        assertTrue(r.succeeded());
    }

    @Test void batchesCannotBeStitchedTogether() {
        var a=row("today","deepseek");
        var b=row("yesterday","ollama");
        assertEquals(List.of(a),DecisionSupport.cohort(List.of(a,b)));
    }

    @Test void singlePlatformMultipleModesIsNotAComparison() {
        var a=row("new","deepseek");
        var b=row("new","deepseek");
        var c=row("old","deepseek");
        var d=row("old","ollama");
        assertEquals(List.of(c,d),DecisionSupport.cohort(List.of(a,b,c,d)));
    }

    @Test void unavailableAndSeededRowsDoNotChangeTheDecision() {
        var a=row("one","deepseek");
        var b=row("one","ollama"); b.errorMessage="timeout";
        var c=row("one","ollama"); c.demoSeed=true;
        assertEquals(List.of(a),DecisionSupport.cohort(List.of(a,b,c)));
    }

    @Test void preservesEveryParagraphExactlyOnce() {
        assertEquals(List.of(3,1,2,4),order(4,3));
        assertEquals(List.of(1,2,3),order(3,1));
        assertThrows(IllegalArgumentException.class,()->order(2,3));
        assertThrows(IllegalArgumentException.class,()->order(2,0));
    }

    private Measure measured(Integer rank,boolean cited) {
        var arm=new LabService.Arm(List.of(),"",rank!=null,rank,List.of(),List.of(),true,cited);
        return new Measure(1,.7,arm,false);
    }
    private Frozen original(int baseline,int versionZero) {
        var round=new Round(0,"","",List.of(1),"",measured(versionZero,true),null,"",null);
        return new Frozen(null,null,"","",List.of(),List.of(),List.of(),measured(baseline,false).answer(),
                null,List.of(round),"","");
    }
    @Test void requiresCitationsAndImprovementWithoutRegressionOrLeakage() {
        var log=original(2,3);
        assertTrue(goal(log,measured(2,true),null));
        assertFalse(goal(log,measured(3,true),null));
        assertFalse(goal(log,measured(2,false),null));
        assertFalse(goal(log,measured(1,true),measured(1,true)));
        assertFalse(goal(original(1,3),measured(2,true),null));
        assertFalse(goal(original(5,5),measured(4,true),null));
        assertFalse(goal(log,measured(null,true),null));
    }

    @Test void missingExplicitPositionCannotBeTreatedAsALowerRank() {
        var unknown=new LabService.Arm(List.of(),"",true,null,List.of(),List.of(),true,false);
        assertFalse(better(measured(1,true).answer(),unknown));
    }
}
