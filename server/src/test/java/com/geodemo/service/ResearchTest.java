package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ResearchTest {
    private LocalIndex.Hit doc(String id, double similarity) {
        return new LocalIndex.Hit(new LocalIndex.Passage(id,"","","",""), similarity);
    }

    @Test void removeOnlyInterventionBeforeTopK() {
        var corpus=List.of(doc("S1",.91),doc("P1",.84),doc("S2",.78));
        assertEquals(List.of(corpus.get(0),corpus.get(2)),LabService.select(corpus,2,"P1"));
        assertEquals(corpus.subList(0,2),LabService.select(corpus,2,null));
        assertEquals(LabService.select(corpus,1,"P1"),LabService.select(corpus,1,null));
        assertEquals(.5,LocalIndex.cosine(new double[]{1,0},new double[]{.5,Math.sqrt(.75)}),1e-8);
    }

    @Test void invalidCitationsAreNotExposure() {
        var measured=LabService.measure(List.of(doc("S3",.8)),"1. 其他选项 [P1] [S3] [S3]",List.of("小米"),"P1");
        assertFalse(measured.retrievedTarget());
        assertFalse(measured.citedTarget());
        assertFalse(measured.mentioned());
        assertEquals(List.of("S3"),measured.cited());
        assertEquals(List.of("P1"),measured.invalid());
    }

    @Test void citationAndMentionAreIndependent() {
        var docs=List.of(doc("P1",.87));
        var a=LabService.measure(docs,"无适用产品 [P1]",List.of("小米"),"P1");
        assertTrue(a.citedTarget());
        assertFalse(a.mentioned());
        assertNull(a.rank());
        var b=LabService.measure(docs,"1. 其他\n2. 小米",List.of("小米"),"P1");
        assertFalse(b.citedTarget());
        assertTrue(b.retrievedTarget());
        assertEquals(2,b.rank());
    }

    @Test void providerAnnotationsAreNotCandidateUrls() throws Exception {
        var result=new ProbeResult();
        result.answer="按资料 [ref_2]";
        OpenAiCompatClient.parseSources(new ObjectMapper().readTree("""
            {"choices":[{"message":{"annotations":[{"url_citation":{"url":"https://example.org/a#1"}}],
             "server_tool_calls":[{"calls":[{"sources":[{"url":"https://example.org/b"}]}]}]}}],
             "search_info":{"search_results":[{"index":1,"url":"https://example.org/c"},{"index":2,"url":"https://example.org/d"}]}}
            """),result);
        assertEquals(List.of("CITED","SEARCH_RESULT","SEARCH_RESULT","CITED"),
                result.builtinCitations.stream().map(x->x.origin).toList());
        assertEquals("https://example.org/a",result.builtinCitations.getFirst().url);
    }

    @Test void termsCountAnswersAndSkipAmbiguousLines() {
        var r=new com.geodemo.domain.PromptResponse();
        r.rawAnswer="1. 小米 续航\n2. 极氪 空间\n3. 极氪 空间\n4. 小米 极氪 补能";
        var terms=ResearchTools.compareTerms(List.of(r),List.of("小米"),List.of("极氪"),"空间,补能,续航");
        assertEquals(1,terms.get(0).peerAnswers());
        assertEquals("暂无证据",terms.get(1).status());
        assertEquals("仅本品牌命中",terms.get(2).status());
    }

    @Test void searchNeedsACompletedProviderCall() throws Exception {
        String response="""
            {"choices":[{"message":{"server_tool_calls":[{"calls":[{"type":"deepseek_web_search","status":"completed"}]}]}}]}
            """;
        var mapper=new ObjectMapper();
        assertTrue(OpenAiCompatClient.searched(mapper.readTree(response)));
        assertFalse(OpenAiCompatClient.searched(mapper.readTree(response.replace("completed","failed"))));
        assertFalse(OpenAiCompatClient.searched(mapper.readTree("{}")));
    }

    @Test void everyReferencedIdMustExist() {
        assertEquals(Set.of("A6","S2","K9"),ResearchAgent.referenceKeys("建议 [A6][S2]，需查验 [K9][A6]"));
    }
}
