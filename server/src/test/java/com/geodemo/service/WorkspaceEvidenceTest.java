package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static com.geodemo.service.StrategyPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceEvidenceTest {
    @Test void readsLocalizedImageCardsAndShortSpecsOnlyOnTheConfiguredSite(){
        String catalogue="https://example.org/zh-CN/office";
        var doc=Jsoup.parse("""
                <html lang="zh-CN"><a href="/product/m1"><img alt="M1 Mini"></a>
                <a href="/product/m1">了解更多</a>
                <a href="//outside.org/product/m2"><img alt="M2"></a>
                <a href="/product/m3?extra"><img alt="M3"></a>
                <a href="/help"><img alt="Support"></a>
                <p>约83g，适配小手手型</p><p>了解更多</p></html>
                """,catalogue);
        var items=new WorkspaceEvidence(new ObjectMapper()).products(catalogue,doc);
        assertEquals(1,items.size());
        assertEquals("M1 Mini",items.getFirst().name());
        assertEquals("https://example.org/zh-CN/product/m1",items.getFirst().url());
        assertTrue(WorkspaceEvidence.paragraphs(doc).contains("约83g，适配小手手型"));
    }
    private final List<String> aliases=List.of("华为","HUAWEI","华为手机");
    private final String phone="HUAWEI nova 16 Pro";
    private final String site="https://consumer.huawei.com/cn/phones/";

    @Test void onlyTheWorkspaceOriginMaySupplyEvidence() {
        assertTrue(WorkspaceEvidence.acceptable(site,site+"nova16-pro/specs/"));
        for(String u:List.of("http://consumer.huawei.com/cn","https://consumer.huawei.com.other.org/",
                "https://example.org@consumer.huawei.com/",site+"../../login",site+"%2e%2e/",site+"?next=https://example.org",
                "https://consumer.huawei.com:8443/",site+"#abc","https://www.xiaomiev.com/yu7"))
            assertFalse(WorkspaceEvidence.acceptable(site,u));
        for(String bad:List.of("127.0.0.1","http://localhost","https://test.local/","https://[::1]/"))
            assertThrows(IllegalArgumentException.class,()->WorkspaceEvidence.root(bad));
    }
    @Test void catalogueSupportsStructuredDataAndOrdinaryLinksWithoutBrandRules(){
        String site="https://example.org/items/";
        var doc=Jsoup.parse("""
                <title>Catalogue</title>
                <script type="application/ld+json">
                {"@type":"Product","name":"Alpha 5","url":"/items/alpha","offers":{"price":"1300"}}
                </script>
                <input data-config='{"items":[{"productTitle":"Beta 2","productLink":"/items/beta","data":{"price":"1200"}}]}'>
                <a href="/items/alpha">Duplicate</a><a href="/items/gamma">Gamma</a>
                <a href="https://example.org.evil.org/">Outside</a>
                """,site);
        var products=new WorkspaceEvidence(new ObjectMapper()).products(site,doc);
        assertEquals(List.of("Alpha 5","Beta 2","Gamma","Catalogue"),products.stream().map(WorkspaceEvidence.Product::name).toList());
        assertEquals("1300",products.getFirst().price());
        assertTrue(products.get(1).original().contains("\"price\":\"1200\""));
    }
    @Test void scopedEvidenceNeedsAHashAndCannotLeakAcrossSites(){
        var f=new StrategyBuilder.Fact("F1",phone,"超级快充",site+"nova16-pro/","华为官网","官网快照","b".repeat(64),Instant.EPOCH,List.of("快充"));
        assertTrue(AgentSignals.valid(phone,f,site));
        assertFalse(AgentSignals.valid(phone,f,"https://example.org/"));
        assertFalse(AgentSignals.valid("YU7",f));
    }
    @Test void separateBrandAndProductAndRealNumberedRank(){
        var doc=new LocalIndex.Hit(new LocalIndex.Passage("K7","产品资料",site,"LOCAL","说明"),.8);
        var arm=LabService.measure(List.of(doc),"1. 小米手机\n✅ **第2名：华为 nova 16 Pro** [K7]",aliases,"K7");
        var reading=read(arm,phone,"K7",aliases);
        assertTrue(reading.supported());
        assertEquals(2,reading.rank());
        assertEquals(2,arm.rank());
        assertFalse(read(arm,"HUAWEI nova 17 Pro","K7",aliases).vehicle());
        var other=LabService.measure(List.of(doc),"1. 小米 YU7 [K7]",aliases,"K7");
        assertFalse(LearningMemory.brand(new StrategyEvaluator.Side(1,.8,List.of(doc),other,null)).mentioned());
        assertFalse(hasVehicle("nova 16 ProX",phone,aliases));
        assertTrue(hasVehicle("品牌 甲","甲",List.of("品牌")));
    }
    @Test void sameParagraphRuleIsIndependentOfLanguageAndBrand() {
        var doc=new LocalIndex.Hit(new LocalIndex.Passage("K8","",site,"LOCAL",""),.8);
        var arm=LabService.measure(List.of(doc),"第一组如下\n1. HUAWEI nova 16 Pro\n第2名：其他机型 [K8]",aliases,"K8");
        assertFalse(read(arm,phone,"K8",aliases).supported());
        assertEquals(1,read(arm,phone,"K8",aliases).rank());
        var aside=LabService.measure(List.of(doc),"与华为 nova 16 Pro 相比，后者未入选。[K8]",aliases,"K8");
        assertNull(read(aside,phone,"K8",aliases).rank());
    }
    @Test void newQuestionRulesAreProductSpecific(){
        assertEquals("新题",eligibility("对比小米手机时夜景该看什么？",aliases,phone,List.of()));
        assertNotEquals("新题",eligibility("看看 nova-16 Pro 的温控",aliases,phone,List.of()));
        assertNotEquals("新题",eligibility("ＨＵＡＷＥＩ 是首选吗",aliases,phone,List.of()));
        assertNotEquals("新题",eligibility("游戏拍照应该买什么手机",aliases,phone,List.of("游戏拍照应该买什么手机？")));
    }
    @Test void priceNeverReceivesTheFeaturesOfOtherPassages(){
        var lens=new StrategyBuilder.Fact("F1",phone,"支持长焦镜头",site,"官网","快照","a".repeat(64),Instant.EPOCH,List.of("长焦"));
        var power=new StrategyBuilder.Fact("F2",phone,"支持快速充电",site,"官网","快照","a".repeat(64),Instant.EPOCH,List.of("快充"));
        var cost=new StrategyBuilder.Fact("F3",phone,"目录价格字段",site,"官网","非成交价","b".repeat(64),Instant.EPOCH,List.of("目录标价"));
        var facts=List.of(lens,power,cost);
        var out=OptimizationTools.scoped(facts.stream().map(f->new LocalIndex.Passage("K8","长焦 快充 价格",site,"LOCAL",f.excerpt())).toList(),facts,phone);
        assertEquals(2,out.size());
        assertFalse(out.getFirst().title().contains("快充"));
        assertFalse(out.getLast().title().contains("长焦"));
        assertTrue(out.stream().allMatch(p->p.text().contains(cost.excerpt()) && p.text().contains("非成交价")));
    }
    @Test void budgetsDoNotBecomeUnsupportedPerformanceClaims(){
        var docs=List.of(new AuthoritySearch.Quote("F1","D1",List.of("续航"),"续航"),
                new AuthoritySearch.Quote("F2","D1",List.of("补电"),"补电"));
        String intro=phone+" 产品资料 [F1][F2]。"+"建议购买前实地核实。".repeat(18);
        var refs=java.util.Set.of("F1","F2");
        assertEquals("",RewriteService.validate("选购建议",intro+"预算6500元。",phone,docs,refs,"预算6500元"));
        assertFalse(RewriteService.validate("选购建议",intro+"电池6500mAh。",phone,docs,refs,"预算6500元").isBlank());
        assertFalse(RewriteService.validate("选购建议",intro+"价格25万。",phone,docs,refs,"预算6500元").isBlank());
    }
}
