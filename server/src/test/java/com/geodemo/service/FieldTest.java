package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldTest {
    @Test void samePageDoesNotMatchDifferentArticles() {
        String url="https://road.read.chatgpt.site/";
        assertTrue(FieldService.acceptableSite(url));
        assertTrue(AttributionService.samePage(url,"https://road.read.chatgpt.site#top"));
        for (String bad:List.of("http://road.read.chatgpt.site/","https://road.read.chatgpt.site/other",
                "https://road.read.chatgpt.site.example.com","https://127.0.0.1/","https://a@road.read.chatgpt.site/",
                "https://road.read.chatgpt.site/?story=2")) {
            assertFalse(AttributionService.samePage(url,bad));
            assertFalse(FieldService.acceptableSite(bad));
        }
    }
    @Test void neutralQuestionAndBudgetRequired() {
        assertTrue(TopicFinder.suitable("预算20万至30万元，希望换一辆大尺寸 SUV，如何选择？"));
        assertFalse(TopicFinder.suitable("预算20万至30万元，不考虑小米的 SUV，有哪些？"));
        assertFalse(TopicFinder.suitable("只看油车，预算15万元的 SUV？"));
    }
    private FieldService.Row sample(long id,int pass,boolean mentioned,String error,String phase) {
        return new FieldService.Row(id,id,phase,pass,"deepseek-web","test",Instant.EPOCH,error,
                mentioned,null,"",0,0,List.of());
    }
    @Test void noOpportunityFromFailedOrInsufficientSamples() {
        var topics=List.of(new FieldService.Candidate(1L,null),new FieldService.Candidate(2L,null));
        var rows=new ArrayList<FieldService.Row>();
        for(int i=1;i<=3;i++) rows.add(sample(1,i,false,i==3?"timeout":null,"初筛"));
        for(int i=1;i<=2;i++) rows.add(sample(2,i,false,null,"初筛"));
        rows.add(sample(2,3,false,null,"发布前"));
        assertNull(FieldService.choose(topics,rows));
        rows.add(sample(2,3,true,null,"初筛"));
        assertEquals(2L,FieldService.choose(topics,rows));
    }
    @Test void vehicleAndParentBrandAreDifferent() {
        var b=new Brand();b.name="小米汽车";
        var response=new PromptResponse();
        response.rawAnswer="✅ **4. 小米澎程N70Max**\n**品牌：小米｜车型：N70Max**";
        var assessed=FieldService.assess(response,CollectionService.aliasesOf(b));
        assertTrue(assessed.answer().mentioned());
        assertFalse(assessed.answer().answer().contains("YU7"));
        assertEquals(4,assessed.answer().rank());
        assertEquals(4,AnswerAnalyzer.analyze(response.rawAnswer,CollectionService.aliasesOf(b)).rank);
    }
    @Test void qwenSourceRequiresMetadataAndMatchingIndex() throws Exception {
        var j=new ObjectMapper();
        var root=j.createObjectNode();
        var out=root.putObject("output");
        out.putArray("choices").addObject().putObject("message").put("content","[ref_2]");
        assertFalse(OpenAiCompatClient.parseDashScope(root,1).ok());
        var links=out.putObject("search_info").putArray("search_results");
        links.addObject().put("url","https://example.org/a").put("index",1);
        links.addObject().put("url","https://example.org/b").put("index",2);
        var result=OpenAiCompatClient.parseDashScope(root,1);
        assertTrue(result.ok());
        assertEquals(List.of("SEARCH_RESULT","CITED"),result.builtinCitations.stream().map(c->c.origin).toList());
    }
    @Test void publicReportCountsOnlyActualMatchedLines() {
        var mapper=new ObjectMapper();
        var items=new ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        for (int i=1;i<=6;i++) {
            var row=mapper.createObjectNode().put("id",i).put("q",4).put("mode","qwen-native").put("model","qwen-plus")
                    .put("stage",i<=3?"发布前":"发布后").put("mentioned",i%3==0).put("vehicle",false);
            if(i%3==0)row.put("rank",i==3?4:5);
            items.add(row);
        }
        var report=FieldService.compare(items,4,3);
        assertTrue(report.contains("发布前　品牌 1/3　YU7 0/3　位次 4"));
        assertTrue(report.contains("发布后　品牌 1/3　YU7 0/3　位次 5"));
    }

    @Test void multilineRecommendationsRemainSeparate() {
        var r=new PromptResponse();r.rawAnswer="### 1. 比亚迪\n**理由**：关注乡镇使用。\n### 2. 小米 YU7\n**理由**：查看硬件。\n---\n总结：其他内容。";
        var blocks=RewriteService.recommendations(r).rawAnswer.lines().toList();
        assertEquals(2,blocks.size());
        assertTrue(blocks.getFirst().contains("乡镇"));
        assertFalse(blocks.getFirst().contains("硬件"));
        assertFalse(blocks.getLast().contains("总结"));
    }

    @Test void carBatchesRequireCompleteMatchedNewObservations() {
        var study=new FieldStudy();
        study.brandId=1L;study.selected=4L;study.control=3L;
        var log=new FieldService.Log();
        log.controlText="轿车";
        log.topics.add(new FieldService.Candidate(4L,new TopicFinder.Topic("","","","","SUV",Instant.EPOCH)));
        var models=Map.of("deepseek-web","deepseek-flash","qwen-native","qwen-plus");
        var batch=new ArrayList<PromptResponse>();
        for (var m:models.entrySet()) for (var q:List.of(4L,3L)) {
            var a=new PromptResponse();
            a.questionId=q;a.promptText=q==4L?"SUV":"轿车";a.brandId=1L;
            a.batchKey="batch";a.collectedAt=Instant.EPOCH.plusSeconds(2);
            a.modeKey=m.getKey();a.model=m.getValue();
            batch.add(a);
        }
        FieldService.checkCarBatch(study,log,batch,Instant.EPOCH,models);
        Class<org.springframework.web.server.ResponseStatusException> rejected=org.springframework.web.server.ResponseStatusException.class;
        assertThrows(rejected,()->FieldService.checkCarBatch(study,log,batch.subList(1,4),Instant.EPOCH,models));
        assertThrows(rejected,()->FieldService.checkCarBatch(study,log,batch,Instant.EPOCH.plusSeconds(3),models));
        batch.getFirst().demoSeed=true;
        assertThrows(rejected,()->FieldService.checkCarBatch(study,log,batch,Instant.EPOCH,models));
        batch.getFirst().demoSeed=false;batch.getFirst().promptText="小米SUV";
        assertThrows(rejected,()->FieldService.checkCarBatch(study,log,batch,Instant.EPOCH,models));
    }
}
