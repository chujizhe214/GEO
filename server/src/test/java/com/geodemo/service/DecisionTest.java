package com.geodemo.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.RequirementAgent.*;
import static com.geodemo.service.DecisionAgent.*;
import com.geodemo.service.LineupExperiment.Arm;
import com.geodemo.service.StrategyEvaluator.Audit;
import com.geodemo.service.StrategyBuilder.Fact;

class DecisionTest {
    private final LineupTest source=new LineupTest();
    private final List<Fact> facts=source.item("MT750",source.category).facts();
    private final Fact feature=facts.getFirst();
    private final Fact price=facts.getLast();
    private final Gate ok=new Gate("D6",true,"",List.of());
    private final Gate absent=rejected("NONE","缺证");
    private final Need hard=new Need(1,"必须支持跨屏","跨屏",Kind.MUST,true,List.of(),"");
    private final Need soft=new Need(1,"最好能在两台电脑上用","多机切换",Kind.PREFER,false,List.of(),"");
    private final Need budget=new Need(1,"不超过100元","预算",Kind.MUST,true,List.of(),"");
    private RequirementAgent.Trace needs(Need n){
        var t=new RequirementAgent.Trace();
        t.intent=new Intent("办公",List.of(n));
        t.relevant=true;
        return t;
    }
    private Assessment checked(State state,Fact f,int branch){
        return new Assessment("D6",List.of(new Check(1,state,List.of(f.id()),branch,"")),
                state==State.YES,state==State.YES?1:0,state==State.PARTIAL?1:0,"");
    }
    private Arm answer(boolean pass,Fact ref){
        var a=source.arm(1,1,true,pass);
        return new Arm(a.product(),a.control(),a.side(),new Audit(pass,"",List.of(ref.id())),facts,a.verified(),"","");
    }
    private Gate check(Need need,State state,Fact ref){
        return inspect(needs(need),"D6",checked(state,ref,0),answer(true,ref),facts);
    }
    @Test void keepingAValidAnswerIsNeverAGain(){
        var d=choose(ok,absent,"ABSTAIN","");
        assertEquals("RESTORE",d.mode());
        assertEquals("old",d.source());
        assertEquals("REVERT",d.action());
        assertEquals("ABSTAIN",d.rawAction());
        assertEquals("RESTORE",choose(ok,ok,"REVERT","").mode());
        assertEquals("KEEP",choose(ok,ok,"KEEP","").action());
        assertEquals("GAIN",choose(ok,ok,"GAIN","").action());
    }
    @Test void rankingNeverOverridesRequirements(){
        assertEquals("auto",choose(absent,ok,"REVERT","").source());
        assertEquals("KEEP",choose(absent,ok,"REVERT","").action());
        assertEquals("",choose(absent,absent,"GAIN","").source());
        assertEquals("ABSTAIN",choose(absent,absent,"ABSTAIN","").action());
        assertEquals("old",choose(ok,absent,"GAIN","").source());
    }
    @Test void rejectUnverifiedHardConstraintsAndUnresolvedConditions(){
        assertTrue(check(hard,State.YES,feature).allowed());
        for(var state:List.of(State.PARTIAL,State.NO,State.UNKNOWN))assertFalse(check(hard,state,feature).allowed());
        var t=needs(hard);t.omitted="必须免驱";
        assertFalse(inspect(t,"D6",checked(State.YES,feature,0),answer(true,feature),facts).allowed());
        t.omitted="";t.relevant=false;
        assertFalse(inspect(t,"D6",checked(State.YES,feature,0),answer(true,feature),facts).allowed());
        assertFalse(inspect(needs(hard),"D6",checked(State.YES,feature,0),answer(false,feature),facts).allowed());
    }
    @Test void sameFactIdCannotTransferBetweenEditions(){
        var changed=new Fact(feature.id(),feature.title(),feature.excerpt(),feature.url(),feature.publisher(),feature.date(),
                StrategyService.hash("different source"),feature.fetchedAt(),feature.terms());
        assertFalse(inspect(needs(hard),"D6",checked(State.YES,changed,0),answer(true,feature),List.of(changed)).allowed());
        assertFalse(inspect(needs(hard),"D7",checked(State.YES,feature,0),answer(true,feature),facts).allowed());
    }
    @Test void onlyAnExplicitAlternativeIsAcceptable(){
        var n=new Need(1,"跨屏或双接收器","替代",Kind.OR,true,List.of("跨屏","双接收器"),"");
        for(int i:List.of(0,1,3))assertEquals(i==1,inspect(needs(n),"D6",checked(State.YES,feature,i),answer(true,feature),facts).allowed());
    }
    @Test void limitedOptionNeedsAuditOfTheSameUsefulFact(){
        var partial=checked(State.PARTIAL,feature,0);
        var t=needs(soft);t.assessments=List.of(partial);
        assertEquals("D6",reserve(t,"NONE"));
        assertEquals("",reserve(t,"D6"));
        assertFalse(limited(needs(hard),partial));
        var accepted=check(soft,State.PARTIAL,feature);
        assertTrue(accepted.allowed());
        assertEquals(List.of(soft.label()),accepted.gaps());
        assertFalse(inspect(t,"D6",partial,answer(true,price),facts).allowed());
        assertFalse(check(soft,State.NO,feature).allowed());
        assertFalse(check(soft,State.PARTIAL,price).allowed());
    }
    @Test void aConfirmedFeatureCannotCompensateForAnExceededBudget(){
        var t=needs(hard);
        t.intent=new Intent("办公",List.of(hard,new Need(2,budget.quote(),budget.label(),Kind.MUST,true,List.of(),"")));
        var a=new Assessment("D6",List.of(new Check(1,State.YES,List.of(feature.id()),0,""),
                new Check(2,State.YES,List.of(price.id()),0,"")),true,2,0,"");
        var g=inspect(t,"D6",a,answer(true,feature),facts);
        assertFalse(g.allowed());
        assertTrue(g.reason().contains("预算"));
        assertFalse(check(budget,State.YES,price).allowed());
    }
    @Test void shortlistAndFullAuditHaveSeparateEvidenceBudgets(){
        var item=source.item("MT750",source.category);
        var scored=new LineupRouter.Scored(item.code(),.1,List.of(feature.id()));
        var compact=(Map<?,?>)card(item,scored).get("facts");
        assertEquals(Set.of(feature.id(),price.id()),compact.keySet());
        assertEquals(5,((Map<?,?>)card(item).get("facts")).size());
        assertTrue(DecisionAgent.RULES.startsWith(DialogueAgent.RULES));
    }
    @Test void budgetRecoveryNeedsTwoSupportedPreferencesAndTheActualOriginalAudit(){
        var t=needs(soft);
        var transfer=facts.get(1);
        t.intent=new Intent("跨设备",List.of(soft,new Need(2,"希望方便传文件","传文件",Kind.PREFER,false,List.of(),""),
                new Need(3,"不超过200元","预算",Kind.MUST,true,List.of(),"")));
        var a=new Assessment("D6",List.of(new Check(1,State.PARTIAL,List.of(feature.id()),0,""),
                new Check(2,State.PARTIAL,List.of(transfer.id()),0,""),new Check(3,State.YES,List.of(price.id()),0,"")),false,1,2,"");
        var prior=answer(true,feature);
        var audited=new Arm(prior.product(),prior.control(),prior.side(),new Audit(true,"",List.of(feature.id(),transfer.id())),facts,true,"","");
        assertFalse(inspect(t,"D6",a,audited,facts,false).allowed());
        assertFalse(inspect(t,"D6",a,prior,facts,true).allowed());
        assertTrue(inspect(t,"D6",a,audited,facts,true).allowed());
        assertFalse(inspect(t,"D6",a,audited,List.of(feature,transfer),true).allowed());
    }
    @Test void independentlyTestOneAlternativeAtATime(){
        var n=new Need(1,"蓝牙或2.4G接收器但得能收纳在鼠标里","连接",Kind.OR,true,
                List.of("蓝牙","2.4G接收器但得能收纳在鼠标里"),"");
        var test=BranchReview.atomic(n);
        assertEquals(n.options(),test.items().stream().map(Need::quote).toList());
        assertTrue(test.items().stream().noneMatch(Need::required));
        assertTrue(BranchReview.allOtherGatesClear(checked(State.UNKNOWN,feature,0),new Intent("连接",List.of(n)),n));
        assertFalse(BranchReview.allOtherGatesClear(checked(State.NO,feature,0),new Intent("连接",List.of(n)),n));
    }
    @Test void requireExplicitStorageAndProtocolOnSameProduct(){
        var p=source.item("MT750",source.category);
        var wifi=new Fact("F6","","蓝牙&无线2.4G&有线连接","","","","",null,List.of());
        var compartment=new Fact("F7","","底部隐形收纳仓，便利自如","","","","",null,List.of());
        var storage=new Fact("F8","","隐藏式接收器收纳仓 避免易丢失烦恼","","","","",null,List.of());
        var text="2.4G接收器但得能收纳在鼠标里";
        assertTrue(BranchReview.evidence(ReviewSources.extend(p,List.of(wifi,compartment)),text,List.of("F7")).isEmpty());
        assertTrue(BranchReview.evidence(ReviewSources.extend(p,List.of(storage)),text,List.of("F8")).isEmpty());
        assertEquals(List.of("F8","F6"),BranchReview.evidence(ReviewSources.extend(p,List.of(storage,wifi)),text,List.of("F8")));
    }
    @Test void noSizeInferenceWithoutBothAQualifierAndMeasurement(){
        assertTrue(BranchReview.dimensional(new Need(1,"鼠标不能太大","尺寸",Kind.MUST,true,List.of(),"")));
        assertFalse(BranchReview.dimensional(new Need(1,"必须放进口袋，不能太大","口袋",Kind.MUST,true,List.of(),"")));
        assertFalse(BranchReview.dimensional(new Need(1,"不能太大，最长100mm","长度",Kind.MUST,true,List.of(),"")));
        assertFalse(BranchReview.measurable(soft,facts));
        assertTrue(DecisionRecovery.guarded(BranchReview.RULES));
    }
}
