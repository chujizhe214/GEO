package com.geodemo.service;

import com.geodemo.domain.AgentExperiment;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.LearningMemory.*;
import static com.geodemo.service.StrategyMixer.*;
import static com.geodemo.service.OptimizationPlanner.Tool;
import static com.geodemo.service.OptimizationPlanner.Tool.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.AgentSignals.*;

class LearningPolicyTest {
    @Test void topicalMetadataOnlyChangesTheIndexTitle() {
        String name=category("电脑外设 · 无线办公鼠标","请推荐适合两台电脑的无线鼠标");
        assertEquals("无线办公鼠标", name);
        assertEquals("",category("电脑外设 · 无线办公鼠标","推荐一款便携键盘"));
        assertEquals("",category("电脑外设 · 示例\n鼠标","无线鼠标"));
        var page=new LocalIndex.Passage("K12","MT760PRO · 电脑","","LOCAL","跨电脑操作控制 文件传输共享");
        var original=new OptimizationTools.Draft(SEMANTIC,"MT760PRO","",List.of(),List.of(page));
        var updated=categorize(original,name).passages().getFirst();
        assertEquals(page.key(),updated.key());
        assertEquals(page.text(),updated.text());
        assertTrue(updated.title().startsWith(name));
        assertSame(original,categorize(original,""));
    }

    @Test void guardOnlyFiresOnEnteringTheUnrelatedTopK() {
        assertTrue(OptimizationTools.intrudes(26,1,5));
        assertTrue(OptimizationTools.intrudes(6,5,5));
        assertFalse(OptimizationTools.intrudes(62,10,5));
        assertFalse(OptimizationTools.intrudes(5,1,5));
    }

    @Test void onlyIndependentCompletedPairedOutcomesWithinTheSamePlanAreEligible(){
        var t=new AgentExperiment();t.brandId=1L;t.digest="version";t.live=true;t.parentId=1L;
        t.independent=true;t.status="完成";t.finishedAt=Instant.EPOCH;t.action="ACCEPT";
        assertTrue(eligible(t,1L,"version"));
        assertFalse(eligible(t,2L,"version"));
        assertFalse(eligible(t,1L,"old"));
        for(String action:List.of("REVIEW","INDEX","FROZEN","ERROR","HOLD","PENDING")){
            t.action=action;assertFalse(eligible(t,1L,"version"));
        }
        t.action="REVERT";t.independent=false;assertFalse(eligible(t,1L,"version"));
        t.independent=true;t.live=false;assertFalse(eligible(t,1L,"version"));
        t.live=true;t.finishedAt=null;assertFalse(eligible(t,1L,"version"));
        t.finishedAt=Instant.EPOCH;t.parentId=null;assertFalse(eligible(t,1L,"version"));
    }
    @Test void learnsJointAndComponentEffectsWithoutUnboundedCredit(){
        var tools=List.of(SEMANTIC,SOURCE);
        var loss=new Feedback(1,tools,"REVERT",-1);
        var win=new Feedback(2,tools,"ACCEPT",1);
        assertEquals(0.5,estimate(List.of()));
        var w=weights(List.of(loss));
        assertEquals(0, w.get(STRUCTURE.ordinal()).uses());
        assertTrue(feedback(tools,w,List.of(loss))<feedback(List.of(SEMANTIC,SITE),w,List.of(loss)));
        assertEquals(0.5,estimate(List.of(loss,win)));
        assertTrue(estimate(Collections.nCopies(500,loss))>0);
        assertTrue(estimate(Collections.nCopies(500,win))<1);
        assertTrue(score(.7,.5,.8,1)>score(.5,.5,.8,1));
    }
    @Test void eachAvailableCombinationAppearsExactlyOnce(){
        var groups=combinations(List.of(Tool.values()));
        assertEquals(25,groups.size());
        assertEquals(25,groups.stream().map(Set::copyOf).distinct().count());
        assertTrue(groups.stream().allMatch(g->g.size()<=3&&!g.isEmpty()));
        assertEquals(3,combinations(List.of(SOURCE,SITE)).size());
    }
    @Test void combiningUsesVerbatimEvidenceAndNeverAddsAnExtraDocumentSlot(){
        var f=new Fact("F6","YU7","小米YU7标准版的快充需使用≥750V充电桩。","https://www.xiaomiev.com/yu7",
                "小米汽车官网","",null,Instant.EPOCH,List.of("快充","充电桩"));
        var base=new LocalIndex.Passage("P1","纯电SUV选车","/read/1","LOCAL","原稿");
        var p=new Plan("YU7","P1","","","",4,base.title(),"",1,List.of(),List.of(),List.of(base),List.of(),
                List.of(f),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),"",List.of());
        var selected=List.of(new Match(f,.4,List.of(),List.of(),true));
        var a=new Analysis("历史问题",0,0,List.of(),List.of(),selected,List.of());
        var draft=compose(p,a,selected,List.of(SEMANTIC,SOURCE,SITE));
        var plus=augment(p,draft);
        assertEquals(base,plus.passages().getFirst());
        assertEquals(1,plus.passages().stream().map(LocalIndex.Passage::key).distinct().count());
        var extra=plus.passages().getLast();
        assertTrue(extra.title().contains("纯电SUV"));
        assertTrue(extra.text().contains(f.url())&&extra.text().contains(f.excerpt())&&extra.text().contains("补电"));
        assertFalse(extra.text().contains(a.monitored()));
        assertEquals(p.baseline(),OptimizationTools.variant(p,plus).baseline());
    }
    @Test void hyphenationAloneCannotCreateARankGain(){
        for(String name:List.of("小米 YU-7","YU-7","小米 YU7","Xiaomi YU 7")){
            var arm=LabService.measure(List.of(),"1. "+name+" [P1]",List.of("小米"),"P1");
            assertEquals(1,StrategyPolicy.read(arm,"YU7","P1").rank());
        }
    }
    @Test void losingAnUnrankedCitationIsStillARegression(){
        var before=new StrategyPolicy.Reading(true,null,true,false,true,true);
        var after=new StrategyPolicy.Reading(true,null,false,false,true,false);
        assertEquals("REJECT",StrategyPolicy.assess(before,after,false,false).action());
    }
    @Test void measureBrandAndVehicleSeparately(){
        var a=LabService.measure(List.of(),"1. 小米 SU7",List.of("小米"),"P1");
        var b=brand(new StrategyEvaluator.Side(2,0,List.of(),a,null));
        assertTrue(b.mentioned());assertEquals(1,b.rank());
        assertFalse(StrategyPolicy.read(a,"YU7","P1").vehicle());
        assertEquals(0,rr(null));assertEquals(0.5,rr(2));
    }
}
