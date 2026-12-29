package com.geodemo.service;

import com.geodemo.domain.PromptResponse;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowTest {
    private PromptResponse answer(long question, int rank) {
        var r = new PromptResponse();
        r.rawAnswer = "answer";
        r.questionId = question;
        r.brandMentioned = rank > 0;
        r.mentionRank = rank;
        return r;
    }

    @Test void repeatedQuestionsAndInvalidRows() {
        var seed = answer(3,1);
        seed.demoSeed = true;
        var failed = answer(4,1);
        failed.errorMessage = "timeout";
        var e = Exposure.from(List.of(answer(1,1),answer(1,4),answer(2,0),seed,failed));
        assertEquals(50,e.mentionRate());
        assertEquals(50,e.firstRate());
        assertEquals(50,e.top3Rate());
        assertEquals(66.7,e.answerRate());
        assertEquals(0,Exposure.from(List.of(seed,failed)).answers());
    }

    @Test void mentionDoesNotImplyFirstPlace() {
        var aliases = List.of("小米 SU7");
        assertEquals(4,AnswerAnalyzer.analyze("4. **小米 SU7**", aliases).rank);
        assertEquals(0,AnswerAnalyzer.analyze("也可考虑小米 SU7", aliases).rank);
        assertEquals(3,AnswerAnalyzer.analyze("| 3 | 小米 SU7 |", aliases).rank);
        assertEquals(0,AnswerAnalyzer.analyze("1. 其他车型\r\n\r\n另有小米 SU7",aliases).rank);
    }

    @Test void exactPublicationLinkRequired() {
        String a = "https://example.org/articles?id=1";
        assertTrue(AttributionService.samePage(a,a+"#fragment"));
        assertFalse(AttributionService.samePage(a,a+"0"));
        assertFalse(AttributionService.samePage(a,"https://example.org/"));
        assertFalse(AttributionService.samePage(a,null));
    }
}
