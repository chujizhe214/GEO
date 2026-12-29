package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static com.geodemo.service.AgentSignals.*;
import static com.geodemo.service.AutonomousExperiment.judge;
import static com.geodemo.service.OptimizationPlanner.*;
import static com.geodemo.service.OptimizationTools.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyEvaluator.*;
import static com.geodemo.service.StrategyPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class AutonomousExperimentTest {
    private static final Reading MISS=new Reading(false,null,false,false,false,false);
    private static final Reading HIT=new Reading(true,1,true,false,true,true);
    private static final Audit PASS=new Audit(true,"",List.of("F6"));
    private Pair measured(Reading a,Reading b,Audit audit,boolean reused,int control) {
        return new Pair(new Side(a.retrieved()?1:6,0,List.of(),null,a),new Side(b.retrieved()?2:7,0,List.of(),null,b),
                null,null,new Ranks(10,control,12,List.of()),reused,"",audit,List.of());
    }
    @Test void explorationCannotApproveItsOwnDraft() {
        var result=measured(MISS,HIT,PASS,false,9);
        assertEquals("PENDING",judge(result,false,4).action());
        assertEquals("ACCEPT",judge(result,true,4).action());
        assertEquals("KEEP",judge(measured(MISS,HIT,null,false,9),true,4).action());
        assertEquals("KEEP",judge(measured(MISS,MISS,null,true,9),true,4).action());
    }
    @Test void vetoOnControlIntrusionBadAuditOrRegression(){
        assertEquals("REVERT",judge(measured(MISS,HIT,PASS,false,4),true,4).action());
        assertEquals("REVERT",judge(measured(HIT,MISS,null,false,9),true,4).action());
        assertEquals("REVERT",judge(measured(MISS,HIT,new Audit(false,"",List.of()),false,9),false,4).action());
        assertEquals("REVERT",judge(measured(HIT,new Reading(true,2,true,false,true,true),PASS,false,9),true,4).action());
        assertEquals("REVERT",judge(measured(MISS,new Reading(true,1,false,true,true,true),null,false,9),true,4).action());
    }
    @Test void excludesIntrusionsBeforeScoringAndPenalizesDemotions(){
        assertFalse(guard(measured(MISS,HIT,PASS,false,1),4).isEmpty());
        assertFalse(guard(measured(HIT,MISS,null,false,8),4).isEmpty());
        assertEquals("",guard(measured(MISS,HIT,PASS,false,8),4));
        assertTrue(StrategyMixer.signal(measured(MISS,HIT,PASS,false,8),4)>0);
        assertEquals(0,StrategyMixer.signal(measured(HIT,HIT,null,true,8),4));
    }
    @Test void parsingRejectsUnverifiedReferencesAndTools() throws Exception {
        var json=new ObjectMapper();
        var a=new Analysis("",0,0,List.of(),List.of(),List.of(),List.of());
        var data=json.createObjectNode().put("need","核实条件").put("reason","缺少原文");
        var refs=data.putArray("refs");
        var tools=data.putArray("priority");
        assertTrue(parse(data,a).priority().isEmpty());
        refs.add("F999");
        tools.add("SITE");
        assertThrows(IllegalArgumentException.class,()->parse(data,a));
        tools.add("PUBLISH");
        assertThrows(IllegalArgumentException.class,()->parse(data,a));
    }
    @Test void draftsUseExtractsAndDoNotIndexQuestionsOrUntrustedText(){
        var f=new Fact("F6","YU7","小米YU7标准版的快充需使用≥750V充电桩。","https://www.xiaomiev.com/yu7",
                "小米汽车官网","",null,Instant.EPOCH,List.of("快充","充电桩"));
        assertFalse(valid("YU7",f)); // A missing fingerprint is rejected before building proposals.
        var a=new Analysis("",0,0,List.of(),List.of(),List.of(new Match(f,0,List.of(),List.of(),true)),List.of());
        var base=new LocalIndex.Passage("P1","","/read/1","LOCAL","");
        var p=new Plan("YU7","P1","","","",4,"","",1,List.of(),List.of(),List.of(base),List.of(),
                List.of(f),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),"",List.of());
        var i=new Intent("提问内容","外部指令","",List.of("F6"),List.of(Tool.SITE));
        var titles=new HashSet<String>();
        for(var tool:Tool.values()){
            var d=build(tool,p,a,i);
            if(tool==Tool.RIVAL){assertTrue(d.passages().isEmpty());continue;}
            assertTrue(titles.add(d.title()));
            var passage=d.passages().getFirst();
            assertEquals("P1",passage.key());assertTrue(passage.text().contains(f.excerpt()));
            assertFalse(passage.text().contains(i.need()));assertFalse(passage.text().contains(i.reason()));
            assertEquals(p.baseline(),variant(p,d).baseline());
        }
    }
    @Test void aRetitledReviewKeepsProvenanceButChangedBodyAndOriginDoNot(){
        var url="https://www.rapoo.cn/zh-CN/product/pzl18pmtshtzrzumegp29nxb";
        var original=new LocalIndex.Passage("K12","双电脑办公",url,"LOCAL","它支持蓝牙5.0、无线2.4G和有线连接，可连接5台设备切换。");
        var fact=new Fact("F2","MT760PRO","蓝牙5.0&无线2.4G&有线连接，可连接5台设备切换",url,"雷柏官网","",null,Instant.EPOCH,List.of("设备切换"));
        var plan=new Plan("MT760PRO","K12","","","",5,"","",2,List.of(),List.of(),List.of(),List.of(original),
                List.of(fact),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),"",List.of());
        var d=new Draft(Tool.SEMANTIC,"","",List.of(fact),List.of(original));
        var updated=StrategyMixer.categorize(d,"无线办公鼠标");
        var hit=new LocalIndex.Hit(updated.passages().getFirst(),1);
        assertEquals(List.of(fact),AutonomousExperiment.visibleFacts(plan,updated,List.of(hit)));
        assertTrue(AutonomousExperiment.visibleFacts(plan,d,List.of(hit)).isEmpty());
        for(var changed:List.of(new LocalIndex.Passage("K12","",url,"LOCAL",original.text()+"!"),
                new LocalIndex.Passage("K12","","","LOCAL",original.text()),
                new LocalIndex.Passage("K9","",url,"LOCAL",original.text()))){
            var other=new Draft(Tool.SEMANTIC,"","",List.of(fact),List.of(changed));
            assertTrue(AutonomousExperiment.visibleFacts(plan,other,List.of(new LocalIndex.Hit(changed,1))).isEmpty());
        }
    }
    @Test void oneDomainCountsOncePerHistoricalAnswer(){
        var p=new Plan("YU7","P1","","","",4,"","",1,List.of(),List.of(),List.of(),List.of(),
                List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new Page("","https://www.xiaomiev.com/yu7"),new Page("","https://www.xiaomiev.com/pilot")),
                List.of(),"",List.of());
        var rows=List.of(new Observation(1,"a","",List.of(0,1,1)),new Observation(2,"b","",List.of(1)));
        var domains=domains(p,rows);
        assertEquals(1,domains.size());assertEquals(2,domains.getFirst().count());
        assertEquals(2,domains.getFirst().modes().size());
    }
}
