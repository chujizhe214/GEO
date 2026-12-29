package com.geodemo.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.geodemo.service.RewriteService.*;
import static com.geodemo.service.AuthoritySearch.*;
import static org.junit.jupiter.api.Assertions.*;

class RewriteTest {
    private static final List<String> NAMES=List.of("小米 YU7","小米汽车");

    @Test void onlyDirectPagesOnTrustedHosts() {
        assertTrue(allowed("https://www.xiaomiev.com/yu7"));
        assertTrue(allowed("https://price.mofcom.gov.cn/article/yjzx/jmjx/202506/63261.html"));
        for (String s:List.of("http://www.xiaomiev.com/yu7","https://www.xiaomiev.com.evil.test/yu7",
                "https://www.xiaomiev.com@localhost/yu7","https://localhost@www.xiaomiev.com/yu7",
                "https://127.0.0.1/test.html","https://www.xiaomiev.com:8085/yu7","https://www.xiaomiev.com/api",
                "https://www.news.cn/../test.html","https://www.news.cn/a.html?q=1","https://www.news.cn/%2e%2e/a.html",
                "https://www.news.cn/a.html#section","https://www.xiaomiev.com/%79u7"))
            assertFalse(allowed(s),s);
    }

    @Test void noUnrelatedModelsOrUnsupportedFigures() {
        String text="小米YU7标准版的快充需使用≥750V充电桩。小米YU7 GT的储物空间说明不适用于其他版本。小米SU7的续航条件需要单独核对。";
        assertEquals(List.of("小米YU7标准版的快充需使用≥750V充电桩。"),extract(text,"YU7",List.of("补能"),false));
        var docs=List.of(new Quote("F1","D1",List.of("补能"),"小米YU7标准版的快充需使用≥750V充电桩。"),
                new Quote("F2","D1",List.of("空间"),"整车最大储物容积1970L。"));
        String body="小米YU7 标准版快充需使用≥750V充电桩 [F1]。整车最大储物容积1970L [F2]。"+"请按个人需求到店核对。".repeat(12);
        assertEquals("",validate("选车",body,"YU7",docs,references(body)));
        for (var invalid:List.of(body.replace("750","900"),body.replace("F2","F99"),body.replace("F1","A1"),body.replace("750","25")))
            assertFalse(validate("选车",invalid,"YU7",docs,references(invalid)).isEmpty());
    }

    private Score score(int v,String text,Integer initial) {
        var raw=new LabService.Arm(List.of(),text,text.contains("小米"),initial,List.of(),List.of(),false,false);
        return measure(v,0,null,raw,false,NAMES);
    }

    @Test void explanationsDoNotOverrideActualRecommendations() {
        var s=score(3,"4. **把补能条件纳入判断**，例如小米YU7标准版。\n## 车型候选\n1. **小米 YU7**——见资料",4);
        assertEquals(4,s.initialRank());
        assertEquals(1,s.answer().rank());
        assertTrue(s.rankLine().startsWith("1."));
        assertNull(score(0,"1. 其他车，比较小米YU7。",1).answer().rank());
        assertNull(score(0,"小米 YU7 暂无数据",null).answer().rank());
        assertEquals(3,score(0,"| 3 | 小米 | YU7 |",null).answer().rank());
        assertEquals(2,score(0,"**2. 小米YU7**",null).answer().rank());
        assertEquals(1,score(0,"1. **小米YU7**：官网车型页明确写明全系标配激光雷达 [P1]。",null).answer().rank());
        assertNull(score(0,"1. 小米YU7官网：查看配置资料。",null).answer().rank());
    }

    @Test void fullWidthSeparatorAfterRankDoesNotHideTheRecommendedBrand() {
        var line="✅ **第1名｜雷柏 VT3 PRO 双高速版（右手大鼠·高背趴握标杆）**";
        var raw=new LabService.Arm(List.of(),line,true,null,List.of(),List.of(),false,false);
        var result=measure(0,0,null,raw,false,List.of("雷柏","Rapoo"));
        assertEquals(1,result.answer().rank());
        assertEquals(line,result.rankLine());
        assertNull(score(0,"第1名｜其他车型，对比小米 YU7",null).answer().rank());
    }

    @Test void incompleteControlAndExplorationNeverIncreaseValidationCount() {
        var no=score(-1,"无资料",null);
        var original=score(0,"提及小米汽车但未给位次",null);
        var last=score(3,"2. 小米 YU7",2);
        var complete=List.of(no,original,last);
        var trials=List.of(new Trial("主问题",1,"",complete),new Trial("探索",0,"",complete),
                new Trial("变式 1",2,"",List.of(no)),new Trial("对照题",1,"",complete),
                new Trial("场景 1",1,"",List.of(no,original,score(3,"无资料",null))));
        var main=summarize(trials,3,false);
        assertEquals(1,main.getFirst().n());
        assertEquals(0,main.getFirst().mentions());
        assertEquals(1,main.get(1).mentions());
        assertEquals(0,main.get(1).ranked());
        assertEquals(0.5,main.getLast().mrr());
        assertEquals(0,summarize(trials,3,true).getLast().mrr());
    }

    @Test void headingAndCitationChangesAloneDoNotCountAsRewriting() {
        var a=new Draft(1,"标题","家庭用车，先试坐再决定 [F1]。","",List.of("F1"),"");
        var b=new Draft(2,"换标题","家庭用车先试坐，再决定 [F2]。","",List.of("F2"),"");
        var delta=change(a,b);
        assertEquals(0,delta.changedPercent());
        assertEquals(List.of("F2"),delta.added());
        assertEquals(List.of("F1"),delta.removed());
    }
}
