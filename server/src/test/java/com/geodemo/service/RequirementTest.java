package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.RequirementAgent.*;

/** Offline boundary checks. The product paragraphs come from LineupTest's MT750 excerpt. */
class RequirementTest {
    final ObjectMapper json=new ObjectMapper();
    final LineupCatalog.Product p=new LineupTest().item("MT750","无线办公鼠标");
    static final String choices="跨屏或微调都行";
    JsonNode item(String quote,String kind,String... options){
        var n=json.createObjectNode().put("quote",quote).put("label",quote).put("kind",kind).put("required",false);
        n.putArray("options").addAll(Arrays.stream(options).map(x->json.getNodeFactory().textNode(x)).toList());
        return n;
    }
    Intent intent(String q,JsonNode... items){
        var d=json.createObjectNode().put("goal","选购");
        d.putArray("items").addAll(List.of(items));
        return parse(q,d);
    }
    JsonNode checked(int id,String state,int branch,String... facts){
        var n=json.createObjectNode().put("id",id).put("state",state).put("branch",branch);
        for(var f:facts)n.withArray("refs").add(f);
        return n;
    }
    JsonNode row(JsonNode... checks){
        var r=json.createObjectNode().put("code",p.code());
        r.putArray("checks").addAll(List.of(checks));
        return r;
    }
    @Test void scopeAndPreferenceAreIndependent(){
        var result=intent("必须支持跨屏且微调，最好顺滑",item("跨屏","PREFER"),item("微调","PREFER"),item("顺滑","MUST"));
        assertEquals(List.of(true,true,false),result.items().stream().map(Need::required).toList());
        assertFalse(intent("最好小于80克",item("最好小于80克","MUST")).items().getFirst().required());
        assertTrue(intent("预算不超过100元",item("预算不超过100元","PREFER")).items().getFirst().required());
        assertFalse(intent("不是必须有微调",item("不是必须有微调","MUST")).items().getFirst().required());
    }
    @Test void onlyExplicitAlternativesWithVerbatimOptions(){
        assertThrows(IllegalArgumentException.class,()->intent("跨屏并微调",item("跨屏并微调","OR","跨屏","微调")));
        assertThrows(IllegalArgumentException.class,()->intent(choices,item(choices,"OR","跨屏","翻页")));
        assertThrows(IllegalArgumentException.class,()->intent(choices,item(choices,"OR","微调","跨屏")));
        assertThrows(IllegalArgumentException.class,()->intent("不接受红或蓝",item("不接受红或蓝","OR","红","蓝")));
        assertThrows(IllegalArgumentException.class,()->intent(choices,item("静音","MUST")));
    }
    @Test void aSingleSupportedBranchSufficesButABadBranchCannotPass(){
        var i=intent(choices,item(choices,"OR","跨屏","微调"));
        assertTrue(i.items().getFirst().required());
        var yes=assess(p,i,row(checked(1,"YES",1,"F1")),"",true);
        for(int branch:List.of(0,3))
            assertFalse(assess(p,i,row(checked(1,"YES",branch,"F1")),"",true).eligible());
        assertTrue(yes.eligible());
        var t=new Trace();t.intent=i;t.assessments=List.of(yes);
        assertEquals("D6",route(t,List.of()).choice());
        assertEquals("跨屏",route(t,List.of()).candidates().getFirst().reason().replace("有依据的条件有",""));
    }
    @Test void aMissingPreferenceDoesNotVetoTheCoreUse(){
        var i=intent("必须跨屏，最好静音",item("必须跨屏","MUST"),item("最好静音","PREFER"));
        var r=row(checked(1,"YES",0,"F1"),checked(2,"UNKNOWN",0));
        assertTrue(assess(p,i,r,"",true).eligible());
        assertFalse(assess(p,i,r,"还需核实硬限制",true).eligible());
        assertFalse(assess(p,i,r,"",false).eligible());
        for(var state:List.of("UNKNOWN","PARTIAL","NO"))
            assertFalse(assess(p,i,row(checked(1,state,0,"F1"),checked(2,"UNKNOWN",0)),"",true).eligible());
        assertThrows(IllegalArgumentException.class,()->assess(p,i,row(checked(1,"YES",0,"F1")),"",true));
    }
    @Test void invalidOrPriceOnlyFactsCannotAuthorizeARecommendation(){
        var i=intent("必须跨屏",item("必须跨屏","MUST"));
        for(String f:List.of("F5","F999"))
            assertFalse(assess(p,i,row(checked(1,"YES",0,f)),"",true).eligible());
        var cheap=intent("预算不超过200元",item("不超过200元","MUST"));
        assertFalse(assess(p,cheap,row(checked(1,"YES",0,"F5")),"",true).eligible());
    }
    @Test void numericContradictionsVetoEvenAnAffirmativeJudgment(){
        var i=intent("必须跨屏，预算不超过150元",item("必须跨屏","MUST"),item("预算不超过150元","MUST"));
        var result=assess(p,i,row(checked(1,"YES",0,"F1"),checked(2,"YES",0,"F5")),"",true);
        assertFalse(result.eligible());
        assertEquals(State.UNKNOWN,result.checks().getLast().state());
        assertTrue(meets("不超过199元",p.facts()));
        assertFalse(meets("至少5000DPI",p.facts()));
    }
    @Test void limitedMatchesRequireSeparateFactsAndCannotOverrideAnObligation(){
        var a=item("希望跨屏顺手","PREFER");var b=item("最好微调方便","PREFER");
        var i=intent("希望跨屏顺手，最好微调方便",a,b);
        var r=row(checked(1,"PARTIAL",0,"F1"),checked(2,"PARTIAL",0,"F4"));
        assertTrue(assess(p,i,r,"",true).eligible());
        assertEquals(0,assess(p,i,r,"",true).fulfilled());
        assertFalse(assess(p,i,row(checked(1,"PARTIAL",0,"F1"),checked(2,"PARTIAL",0,"F1")),"",true).eligible());
        var hard=intent("必须跨屏，最好微调方便",item("必须跨屏","MUST"),b);
        assertFalse(assess(p,hard,r,"",true).eligible());
    }
    @Test void forgedAndDuplicateProductsAreRejected(){
        for(var list:List.of(List.of("D6","D6"),List.of("D7")))
            assertThrows(IllegalArgumentException.class,()->codes(json.valueToTree(Map.of("codes",list)),List.of(p)));
    }
}
