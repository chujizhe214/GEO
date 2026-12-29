package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.DialogueAgent.*;
import org.springframework.web.server.ResponseStatusException;

/** Structural tests only. These conversations never enter the trial ledger or the report. */
class DialogueTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final String original="办公要在两台设备间切换，怎么选？";
    JsonNode prompt(String topic,String anchor,String question){
        return json.valueToTree(Map.of("topic",topic,"anchor",anchor,"ask",true,"question",question,"reason","判断能否满足连接要求"));
    }
    Trace pending(){
        var d=new Trace();
        d.turns.add(parse(prompt("CONNECTION","两台设备","分时切换是否可以？"),original,d));d.token="one";
        return d;
    }
    @Test void rejectUngroundedAndPrivateRequests(){
        assertThrows(IllegalArgumentException.class,()->parse(prompt("TASK","户外","具体用在哪里？"),original,new Trace()));
        assertThrows(IllegalArgumentException.class,()->parse(prompt("TASK","办公","请提供手机号码？"),original,new Trace()));
        assertThrows(IllegalArgumentException.class,()->parse(prompt("OTHER","办公","请问验证码是？"),original,new Trace()));
        assertThrows(IllegalArgumentException.class,()->parse(prompt("UNKNOWN","办公","具体用在哪里？"),original,new Trace()));
    }
    @Test void tradeoffDoesNotCreateAnAlternativeOrDropTheBudget(){
        String q="纠结是选轻便好带的还是电池特别耐用的，预算300以内";
        var intent=grounded(q,new Trace(),q,json.valueToTree(Map.of("goal","办公","items",List.of(
                Map.of("quote","轻便好带的还是电池特别耐用的","label","取舍","kind","OR","options",List.of("轻便好带","电池特别耐用")),
                Map.of("quote","预算300以内","label","预算","kind","PREFER")))));
        assertEquals(List.of(false,false,true),intent.items().stream().map(RequirementAgent.Need::required).toList());
        assertTrue(intent.items().stream().noneMatch(n->n.kind()==RequirementAgent.Kind.OR));
    }
    @Test void scheduleIsBackgroundButActualProductRequirementsArePreserved(){
        assertTrue(usage("每天连续用鼠标6小时以上"));
        assertFalse(usage("每天需要连续工作6小时"));
        assertFalse(usage("每天必须支持6小时连续工作"));
        assertFalse(usage("按每天8小时计算，续航至少24个月"));
        assertFalse(usage("不能每周换一次电池"));
        assertFalse(usage("每天用两台设备"));
    }
    @Test void keepPreviousCandidateWithoutGivingItPriority(){
        var items=List.of("D5","D4","D7");
        assertEquals(List.of("D5","D4","D7","D12"),RequirementAgent.includeOriginal(items,"D12"));
        assertEquals(items,RequirementAgent.includeOriginal(items,"D5"));
        assertEquals(items,RequirementAgent.includeOriginal(items,"NONE"));
    }
    @Test void twoQuestionsInOneAreNotASingleTurn(){
        assertThrows(IllegalArgumentException.class,()->parse(prompt("TASK","办公","有哪些要求？预算多少？"),original,new Trace()));
    }
    @Test void adequateRequirementsFinishWithoutAQuestion(){
        var d=new Trace();
        assertNull(parse(json.valueToTree(Map.of("ask",false,"reason","条件已经明确")),original,d));
        assertEquals("条件已经明确",d.stop);
        assertEquals(original,effective(original,d));
    }
    @Test void answerCanResumeAfterStorageAndOnlyOnce()throws Exception{
        var log=new LineupExperiment.Log();log.dialogue=pending();
        var d=json.readValue(json.writeValueAsString(log),LineupExperiment.Log.class).dialogue;
        assertThrows(ResponseStatusException.class,()->answer(d,"bad","可以",false));
        answer(d,"one","分时即可",false);
        assertThrows(ResponseStatusException.class,()->answer(d,"one","不行",false));
        assertFalse(source(original,d,"是否可以"));
        assertTrue(source(original,d,"分时即可"));
        assertTrue(effective(original,d).endsWith("用户补充：分时即可"));
        assertNull(parse(prompt("CONNECTION","分时即可","是两台同时用吗？"),original,d));
        assertNull(parse(prompt("OTHER","办公","分时切换是否可以？"),original,d));
    }
    @Test void blankAndOversizeRepliesCannotAdvance(){
        var d=pending();
        for(var value:List.of("。"," ","内".repeat(201),"\0A"))
            assertThrows(ResponseStatusException.class,()->answer(d,"one",value,false));
        assertThrows(ResponseStatusException.class,()->answer(d,"one","填写了回答",true));
        assertEquals("one",d.token);
    }
    @Test void skipCannotAddAssumptionsOrStartAnotherModelCall(){
        var d=pending();answer(d,"one","",true);
        assertEquals(original,effective(original,d));
        assertFalse(new DialogueAgent(null).interview(null,"",original,d,null,null,msg->fail()));
    }
    @Test void secondTurnKeepsFirstAndCapsRequests(){
        var d=pending();answer(d,"one","分时即可",false);
        d.turns.add(parse(prompt("BUDGET","分时即可","还有预算上限吗？"),original,d));d.token="two";
        answer(d,"two","没有预算限制",false);
        assertFalse(new DialogueAgent(null).interview(null,"",original,d,null,null,msg->fail()));
        assertTrue(effective(original,d).contains("分时即可"));
        assertTrue(effective(original,d).contains("没有预算限制"));
    }
}
