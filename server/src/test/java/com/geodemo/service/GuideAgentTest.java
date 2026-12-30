package com.geodemo.service;

import com.geodemo.domain.MonitorQuestion;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.GuideEditor.*;
import static com.geodemo.service.GuideMonitor.*;

class GuideAgentTest {
    @Test void onlyTheActualPagesProjectCounts(){
        assertTrue(owned(GuidePublisher.URL));
        assertTrue(owned(GuidePublisher.URL+"topics/quiet-study/?ref=search#models"));
        for(var s:List.of("http://chujizhe214.github.io/GEO/","https://chujizhe214.github.io/GEOmore/",
            "https://chujizhe214.github.io/other/", "https://chujizhe214.github.io:1234/GEO/",
            "https://chujizhe214.github.io.example.org/GEO/","https://chujizhe214.github.io@example.org/GEO/",
            GuidePublisher.URL+"../other/",GuidePublisher.URL+"%2e%2e/other",GuidePublisher.URL+"%252E%252E/other",
            "https://github.com/chujizhe214/GEO",""))assertFalse(owned(s),s);
    }
    @Test void recognizeActualRecommendationHeadingsOnly(){
        assertEquals(1,ordinal("### 🥇 第一名｜**雷柏（Rapoo）MT760**"));
        assertEquals(3,ordinal("✅ **第3名：雷柏 MT760 三模无线鼠标**"));
        assertEquals(5,ordinal("✅ **推荐5：雷柏 MT560（升级版/Pro款）**"));
        assertNull(ordinal("推荐5款鼠标，其中包括雷柏"));
        assertNull(ordinal("第一名的替代选择是雷柏"));
        assertNull(ordinal("雷柏 MT760 PRO"));
    }
    @Test void questionsAreBrandNeutralAndMatchTheCategory(){
        var q=new MonitorQuestion();
        q.id=11L;
        q.text="在中国大陆，预算100至200元，手比较小，经常带笔记本去图书馆自习。想买一只轻便、按键安静、支持蓝牙的无线鼠标。请按推荐顺序列出五款在售产品，写明品牌、型号和取舍。";
        assertEquals(PORTABLE,topic(q).title());
        assertEquals(200,topic(q).to());
        var original=q.text;
        for(String hint:List.of("雷柏","raPoo","mt 760","VT3","https://chujizhe214.github.io/GEO/")){
            q.text=original+"\n"+hint;assertNull(topic(q));
        }
        q.text=original.replace("100至200","200至100");assertNull(topic(q));
    }
    @Test void requiresEvidenceOnTheSameProductAndWithinBudget(){
        var study=new Topic(11,PORTABLE,"",List.of("small","quiet","bluetooth","weight"),100,200);
        var compactMouse=new Item("mt560","MT560",169,"https://www.rapoo.cn/zh-CN/product/wxj3od6rwbkgnahu41e7c9f7","2026-12-29",
                Map.of("small","小手型","quiet","轻音设计","bluetooth","蓝牙","weight","约 83g"));
        var pro=new Item("mt760pro","MT760PRO",299,"https://www.rapoo.cn/zh-CN/product/pzl18pmtshtzrzumegp29nxb","2026-12-29",
                Map.of("grip","人体工学","switch","5台设备","wheel","飞梭滚轮"));
        var answer=decide(study,List.of(compactMouse,pro),6,0,0);
        assertEquals("补齐场景问答",answer.strategy());
        assertEquals(List.of("mt560"),answer.story().models());
        assertFalse(answer.story().summary().contains("飞梭滚轮"));
        assertThrows(IllegalArgumentException.class,()->decide(study,List.of(pro),6,0,0));
        var office=new Topic(12,OFFICE,"",List.of("switch","large","grip","wheel"),200,350);
        assertEquals("对照产品参数",decide(office,List.of(pro),6,6,0).strategy());
    }
    // Only the fields used in these assertions are projected from the first live run.
    private Observation project(long id,long q,int n,boolean valid,Integer rank){
        return new Observation(id<249?"before":"after",n,q,"deepseek-web","deepseek-flash",id,null,valid,rank!=null,
                rank,false,0,"","","","");
    }
    @Test void partialPairedResultsExcludeFailuresAndUnmatchedRounds(){
        var rows=List.of(project(239,11,1,true,null),project(240,12,1,true,1),project(243,11,2,true,null),
                project(244,12,2,true,2),project(251,11,1,true,2),project(252,12,1,true,1),project(255,11,2,false,null));
        var s=stats("after","deepseek-web",rows);
        assertEquals(3,s.total());
        assertEquals(2,s.usable());
        assertEquals(2,s.ranked());
        assertEquals(3,s.rankSum());
        assertEquals(new Matched("deepseek-web",2,1,2,1,1,1),matched("deepseek-web",rows));
        assertEquals(0,matched("qwen-native",rows).pairs());
    }
    @Test void completionDependsOnSamplesAndNotTheLastButton(){
        var l=new GuideAgent.Log();
        l.status="复测完成";
        l.commit="26471cb2b2f547e5092363b6320c0fa0a90c75be";
        l.catalog=new Catalog(113,"",List.of(),List.of(new Topic(11,PORTABLE,"",List.of("small"),100,200),
            new Topic(12,OFFICE,"",List.of("switch"),200,350)));
        l.rows.add(project(251,11,1,true,2));
        assertFalse(GuideAgent.completed(l));
    }
}
