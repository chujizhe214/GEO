package com.geodemo.service;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.StrategyPolicy.*;
import static com.geodemo.service.StrategyBuilder.*;

class StrategyTest {
    private final Reading miss=new Reading(false,null,false,false,false,false);
    private final Reading hit=new Reading(true,1,true,false,true,true);

    @Test void rejectsBrandHintsAndRepeatedOrNearlyRepeatedPrompts(){
        var old="预算二十八万，希望家庭用车适合日常通勤，帮我推荐一下合适的大尺寸纯电SUV";
        assertNotEquals("新题",eligibility("小 米 ＹＵ７ 怎么样",List.of(),"YU7",List.of()));
        assertNotEquals("新题",eligibility(old+"？",List.of(),"YU7",List.of(old)));
        assertNotEquals("新题",eligibility(old.replace("日常","城市"),List.of(),"YU7",List.of(old)));
        assertEquals("新题",eligibility("家里老人乘车，关注后排上下车是否方便",List.of(),"YU7",List.of(old)));
    }
    @Test void invalidOrUnrelatedCitationsNeverQualify(){
        var evidence=new LocalIndex.Hit(new LocalIndex.Passage("P1","","","LOCAL",""),0.5);
        var a=LabService.measure(List.of(evidence),"1. 小米 YU7 [P9]",List.of("小米"),"P1");
        assertTrue(read(a,"YU7","P1").invalid());
        assertFalse(read(a,"YU7","P1").supported());
        var b=LabService.measure(List.of(evidence),"1. 小米 YU7\n2. 其他车型 [P1]",List.of("小米"),"P1");
        assertFalse(read(b,"YU7","P1").supported());
    }
    @Test void productNamesDoNotCrossAndAMentionIsNotARank(){
        assertFalse(hasVehicle("小米 SU7，澎程 N70","YU7"));
        assertFalse(hasVehicle("YU70","YU7"));
        assertTrue(hasVehicle("小米 YU-7","YU7"));
        var a=LabService.measure(List.of(),"不列入候选的小米 YU7",List.of("小米"),"P1");
        assertNull(read(a,"YU7","P1").rank());
        var b=LabService.measure(List.of(),"**1. 小米 YU7**",List.of("小米"),"P1");
        assertEquals(1,read(b,"YU7","P1").rank());
    }
    @Test void noMutationOnReviewReuseOrBlockedVersion(){
        assertEquals("REVIEW",decide(miss,hit,false,false,false,false).action());
        assertEquals("KEEP",decide(miss,miss,true,true,true,false).action());
        assertEquals("REVIEW",decide(miss,hit,true,false,false,true).action());
        assertEquals("KEEP",decide(miss,new Reading(true,null,false,false,false,false),true,false,false,false).action());
    }
    @Test void distinguishBeforeAndAfterActivation(){
        assertEquals("ACTIVATE",decide(miss,hit,true,false,false,false).action());
        assertEquals("REJECT",decide(hit,miss,true,false,false,false).action());
        assertEquals("ROLLBACK",decide(hit,miss,true,false,true,false).action());
        assertEquals("ROLLBACK",decide(hit,new Reading(true,4,true,false,true,true),true,false,true,false).action());
        assertEquals("KEEP",decide(new Reading(true,null,false,false,false,false),miss,true,false,true,false).action());
    }
    @Test void auditAndControlAreBinding(){
        var a=new StrategyEvaluator.Side(9,0,List.of(),null,miss);
        var b=new StrategyEvaluator.Side(1,0,List.of(),null,hit);
        var failed=new StrategyEvaluator.Audit(false,"",List.of());
        var guard=new StrategyEvaluator.Ranks(7,2,10,List.of());
        var pair=new StrategyEvaluator.Pair(a,b,null,null,guard,false,"",failed,List.of());
        assertEquals("ROLLBACK",StrategyService.decidePair(pair,true,"ACTIVE",4).action());
        assertEquals("REVIEW",StrategyService.decidePair(pair,false,"ACTIVE",4).action());
        var unaudited=new StrategyEvaluator.Pair(a,b,null,null,guard,false,"",null,List.of());
        assertEquals("REJECT",StrategyService.decidePair(unaudited,true,"READY",4).action());
    }
    @Test void sourceSelectionAndUniqueFactLabels(){
        var a=new Fact("F1","YU7","左右转向时，盲区影像直接在后视镜附近展示。","https://www.xiaomiev.com/yu7","","","",Instant.EPOCH,List.of());
        var b=new Fact("F2","SU7","新一代SU7","https://www.xiaomiev.com/pilot","","","",Instant.EPOCH,List.of());
        var selected=classify("YU7",List.of(a,a,b),Set.of("F1","F2"));
        assertEquals(1,selected.size());
        assertTrue(selected.getFirst().terms().contains("盲区影像"));
        assertNotEquals(StrategyStore.prefix(1),StrategyStore.prefix(11));
        assertFalse(StrategyStore.prefix(11).startsWith(StrategyStore.prefix(1)));
    }
    @Test void chooseUsingCitationsBeforePosition(){
        var first=new Choice(1,true,false,true,1,9,"");
        var second=new Choice(2,true,true,true,2,8,"");
        assertEquals(second,choose(List.of(first,second)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->choose(List.of()));
    }
}
