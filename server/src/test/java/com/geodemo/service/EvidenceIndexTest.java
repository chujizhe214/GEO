package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static com.geodemo.service.AgentSignals.*;
import static com.geodemo.service.LearningMemory.*;
import static com.geodemo.service.LocalIndex.*;
import static com.geodemo.service.OptimizationPlanner.Tool.*;
import static com.geodemo.service.StrategyBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

class EvidenceIndexTest {
    // Excerpts from the local Rapoo product snapshot, used only as unit test inputs.
    static final String URL="https://www.rapoo.cn/zh-CN/product/pzl18pmtshtzrzumegp29nxb";
    static final String HASH="6afbe2dd91bf13180517d3841ffcad6290a53c42982da0ff05b9184c634cad5d";
    static final String life="满电量无线2.4G连续使用续航约144小时 满电量蓝牙连续使用续航约150小时";
    static final Fact grip=fact("F1","· 弓背型人体工学，多重材质手感","人体工学",URL,HASH);
    static final Fact wireless=fact("F2","蓝牙5.0&无线2.4G&有线连接，可连接5台设备切换","设备切换",URL,HASH);
    static final Fact power=new Fact("F3","MT760PRO · 续航、蓝牙",life,URL,"雷柏官网","官网快照",
            HASH,Instant.EPOCH,List.of("续航","蓝牙"));
    static Fact fact(String id,String quote,String tag,String url,String hash) {
        return new Fact(id,"MT760PRO · "+tag,quote,url,"雷柏官网","官网快照",hash,Instant.EPOCH,List.of(tag));
    }
    static Plan plan(Fact other) {
        var original=new Passage("K12","雷柏",URL,"LOCAL",grip.excerpt());
        return new Plan("MT760PRO","K12","","","",5,original.title(),"",1,List.of(),List.of(),List.of(original),
                List.of(),List.of(grip,other),List.of(),List.of(),List.of("雷柏"),List.of(),List.of(),List.of(),"",List.of());
    }
    static Analysis analysis(Plan p) {
        var selected=p.facts().stream().map(f->new Match(f,0,List.of(),List.of(),true)).toList();
        return new Analysis("",0,0,List.of(),List.of(),selected,List.of());
    }
    static OptimizationTools.Draft draft(Plan p){
        var a=analysis(p);
        return StrategyMixer.compose(p,a,a.evidence(),List.of(STRUCTURE,SEMANTIC,SITE));
    }

    @Test void oldPassageFingerprintsAndTheModelPayloadExcludeIndexKeys() throws Exception {
        var json=new ObjectMapper();
        String original="{\"key\":\"K12\",\"title\":\"雷柏\",\"url\":\""+URL+"\",\"kind\":\"LOCAL\",\"text\":\""+grip.excerpt()+"\"}";
        assertEquals(original,json.writeValueAsString(json.readValue(original,Passage.class)));
        var p=plan(wireless);
        var d=draft(p);
        var linked=EvidenceIndex.connect(p,analysis(p),d,"无线办公鼠标",false);
        var child=linked.passages().getFirst();
        assertEquals(d.passages().getFirst().embedding(),child.embedding());
        assertFalse(child.document().text().contains("关联检索词"));
        assertFalse(json.writeValueAsString(child.document()).contains("indexText"));
        assertEquals(child,json.readValue(json.writeValueAsString(child),Passage.class));
        assertNotEquals(json.writeValueAsString(child.document()),json.writeValueAsString(child));
    }
    @Test void linkedPassagesShareOneSlotAndPreserveFullQuotes(){
        var p=plan(wireless);
        var d=draft(p);
        var linked=EvidenceIndex.connect(p,analysis(p),d,"无线办公鼠标",true);
        assertTrue(linked.passages().size()>d.passages().size());
        assertEquals(1,linked.passages().stream().map(Passage::key).distinct().count());
        for(var hit:linked.passages()){
            assertTrue(hit.text().length()<=380);
            assertEquals(1,EvidenceIndex.overlap(AutonomousExperiment.visibleFacts(p,linked,List.of(new Hit(hit,1))),p.facts()));
        }
        assertEquals(0,EvidenceIndex.overlap(List.of(),p.facts()));
        assertEquals(.5,EvidenceIndex.overlap(List.of(grip),p.facts()));
    }
    @Test void noCrossSnapshotJoinsOrAnotherModelPage(){
        for(var other:List.of(fact("F2",wireless.excerpt(),"设备切换",URL,"0".repeat(64)),
                fact("F2",wireless.excerpt(),"设备切换",URL+"x",HASH))){
            var p=plan(other);
            var d=draft(p);
            assertSame(d,EvidenceIndex.connect(p,analysis(p),d,"无线办公鼠标",true));
        }
    }
    @Test void historyWindowAndChoiceCreditsCannotManufactureRewards(){
        var rows=new ArrayList<>(List.of(Outcome.AUDIT,Outcome.MISS));
        rows.addAll(Collections.nCopies(12,Outcome.OTHER));
        assertFalse(diagnose(rows).needsContext());
        rows.add(Outcome.MISS);
        assertFalse(diagnose(rows).needsContext());
        rows.add(Outcome.MISS);
        assertTrue(diagnose(rows).needsContext());
        assertEquals(12,diagnose(rows).window());
        var history=List.of(new Feedback(1,List.of(SITE),"REVERT",-1,EvidenceIndex.SINGLE));
        assertTrue(StrategyMixer.layoutCredit(.5,history,EvidenceIndex.SINGLE)<.5);
        assertEquals(.5,StrategyMixer.layoutCredit(.5,history,EvidenceIndex.LINKED));
    }
    static WorkspaceEvidence.Page page(String name,String hash) {
        var doc=Jsoup.parse("<main><div><h2>"+name+"</h2><p>"+grip.excerpt()+"</p><p>"+wireless.excerpt()+"</p><p>"+life+"</p></div></main>");
        return new WorkspaceEvidence.Page(URL,doc,hash,Instant.EPOCH);
    }
    @Test void sourceRecoveryRequiresTheExactProductPageAndKeepsUnits(){
        var p=plan(wireless);
        assertTrue(SourceRecovery.paragraphs(p,grip,page("MT760 mini",HASH)).isEmpty());
        assertTrue(SourceRecovery.paragraphs(p,grip,page(p.vehicle(),"0".repeat(64))).isEmpty());
        var lines=SourceRecovery.paragraphs(p,grip,page(p.vehicle(),HASH));
        assertEquals(List.of(life),lines);
        var extra=SourceRecovery.select(p,grip,List.of(life,"· 一个鼠标接住所有设备"),List.of("一款无线鼠标的续航有多长","无线鼠标连接几台设备"));
        assertEquals(List.of(power),extra);
        var d=EvidenceIndex.connect(p,analysis(p),draft(p),"无线办公鼠标",true,extra);
        assertEquals(3,d.facts().size());
        var hit=d.passages().getFirst();
        assertTrue(hit.text().contains(life));
        assertTrue(AutonomousExperiment.visibleFacts(p,d,List.of(new Hit(hit,1))).contains(power));
        assertFalse(AutonomousExperiment.visibleFacts(p,d,List.of()).contains(power));
        assertFalse(p.facts().contains(power));
    }
    @Test void anOverlongOrUnrelatedFactCannotBeSmuggledInByAnIndexKey(){
        var p=plan(wireless);
        var d=draft(p);
        var longQuote=fact("F3",life.repeat(12),"续航",URL,HASH);
        var foreign=fact("F4",life,"续航",URL,"0".repeat(64));
        assertSame(d,EvidenceIndex.connect(p,analysis(p),d,"无线办公鼠标",true,List.of(longQuote,foreign)));
    }
}
