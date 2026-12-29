package com.geodemo.service;

import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.DecisionRecovery.*;
import static com.geodemo.service.RequirementAgent.*;
import static com.geodemo.service.LineupRouter.Scored;

class DecisionRecoveryTest {
    final Need budget=new Need(1,"预算卡死在200元以内","预算",Kind.MUST,true,List.of(),"");
    final Need channel=new Need(2,"不考虑二手","渠道",Kind.MUST,true,List.of(),"");
    @Test void purchaseBoundaryDoesNotEliminatePriceOrExplicitSellerProof(){
        var t=new Trace();
        var result=scopePurchase(new Intent("购买",List.of(budget,channel)),t);
        assertEquals(List.of(channel.quote()),t.purchase);
        assertTrue(result.goal().contains(channel.quote()));
        assertEquals(List.of(budget),result.items());
        var proof=new Need(2,"必须证明是未拆封正品","成色",Kind.MUST,true,List.of(),"");
        assertEquals(List.of(budget,proof),scopePurchase(new Intent("购买",List.of(budget,proof)),new Trace()).items());
        assertEquals(List.of(channel),scopePurchase(new Intent("购买",List.of(channel)),new Trace()).items());
    }
    @Test void indexedRecoveryKeepsHardConditionsAndExcludesAgentAssumptions() throws Exception {
        var d=new DialogueAgent.Trace();
        d.turns.add(new DialogueAgent.Turn(DialogueAgent.Topic.COMPATIBILITY,"设备","要支持苹果电脑吗？","",null,"必须支持2.4G",null));
        var parts=fragments("想要便携性和稳定性。",d,false);
        assertEquals(List.of("想要便携性和稳定性","必须支持2.4G"),parts);
        assertEquals(List.of(parts.getFirst()),fragments("想要便携性和稳定性。",d,true));
        var raw=new ObjectMapper().readTree("""
                {"goal":"移动办公","items":[{"id":1,"hard":false},{"id":2,"hard":false}]}""");
        assertTrue(indexed(parts,raw).items().getLast().required());
        assertThrows(IllegalArgumentException.class,()->indexed(List.of(parts.getFirst()),raw));
        assertThrows(IllegalArgumentException.class,()->indexed(parts,new ObjectMapper().readTree("""
                {"goal":"移动办公","items":[{"id":1,"hard":false}]}""")));
    }
    @Test void secondSearchUsesUnreadProductsOnlyAndHonorsVeto(){
        var t=new Trace();
        var f=new LineupTest();
        var p=f.item("MT750",f.category);
        t.intent=new Intent("办公",List.of(new Need(1,"要跨屏传输","跨屏传输",Kind.MUST,true,List.of(),"")));
        t.relevant=true;
        var check=new Check(1,State.UNKNOWN,List.of(),0,"");
        t.assessments=List.of(new Assessment("other",List.of(check),false,0,0,""));
        var rank=List.of(new Scored(p.code(),.2,List.of()));
        assertEquals(List.of(p),expand(List.of(p),rank,t));
        t.omitted="硬性要求";
        assertTrue(expand(List.of(p),rank,t).isEmpty());
        t.omitted="";
        t.assessments=List.of(new Assessment(p.code(),List.of(check),false,0,0,""));
        assertTrue(expand(List.of(p),rank,t).isEmpty());
    }
    @Test void policiesAreSealedAndDistinct(){
        assertTrue(guarded(DecisionRecovery.CURRENT));
        assertTrue(guarded(DecisionAgent.RULES));
        assertTrue(guarded(DecisionRecovery.RULES));
        assertFalse(guarded(DialogueAgent.RULES));
        assertFalse(guarded(null));
        assertNotEquals(DecisionAgent.RULES,DecisionRecovery.RULES);
    }
    @Test void keepTheFullAlternativeIncludingItsOwnCondition(){
        var frequency=new Need(1,"我每天至少换3次使用地点","频次",Kind.MUST,true,List.of(),"");
        var route=new Need(2,"蓝牙配对必须10秒内搞定 可以接受2.4G接收器但得能收纳在鼠标里","连接方式",Kind.MUST,true,List.of(),"");
        var t=contextual(new Intent("移动办公",List.of(frequency,route)));
        assertTrue(t.goal().contains(frequency.quote()));
        assertEquals(1,t.items().size());
        var n=t.items().getFirst();
        assertEquals(1,n.id());
        assertTrue(n.required());
        assertEquals(Kind.OR,n.kind());
        assertEquals(List.of("蓝牙配对必须10秒内搞定","2.4G接收器但得能收纳在鼠标里"),n.options());
    }
    @Test void cannotInventPermissionToRelaxAGate(){
        for(String text:List.of("我每天要切换3个设备","我每天至少换3次使用地点必须支持快充","蓝牙和接收器都要",
                "蓝牙必须有，不可以接受2.4G接收器","要求蓝牙，不接受接收器","蓝牙和2.4G同时，可以接受接收器")){
            var need=new Need(1,text,"前提",Kind.MUST,true,List.of(),"");
            var input=new Intent("办公",List.of(need,channel));
            assertEquals(input,contextual(input));
        }
    }
}
