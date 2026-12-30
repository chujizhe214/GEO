package com.geodemo.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.ResearchBrief.*;
import static com.geodemo.service.ResearchBrief.Scope.*;

class ResearchBriefTest {
    @Test void enablingAutonomyMustNotNarrowTheOriginalGoal() {
        for(String query:List.of("雷柏怎么提高自己的ai提及率，怎么优化","华为手机如何提高大模型推荐率？",
            "对比近30天各个场景，小米汽车的 GEO 优化策略是什么？","找出最需要优化的三个问题，怎么提高品牌提及率？",
            "不要选一道题，整体应该怎么提升可见度？")){
            assertEquals(BRAND,scope(query,false,true),query);
            assertEquals(BRAND,scope(query,false,false),query);
        }
    }

    @Test void preserveSpecificQueriesFollowupsAndExperiments() {
        for(String query:List.of("为什么你优先推荐这个？","分析 Q13 怎么提高提及率","复盘多轮优化实验 #2，提及率怎么提高？",
            "对比 DeepSeek 和千问同批提及率，怎么优化？","结合原始回答，分析影响排名的关键词","列出还未审核的稿件","分析雷柏在千问上怎么提高提及率","根据近7天样本分析怎么提高提及率",
            "推荐三个问题","自己选择最值得处理的问题，给出两个方向")){
            assertEquals(REQUEST,scope(query,false,true),query);
        }
        assertEquals(REQUEST,scope("如何提高提及率？请写稿",true,true));
    }

    @Test void explicitlyDelegatedSingleQuestionStillUsesThePicker() {
        for(String q:List.of("对照最近的同批模型结果，自己选择最值得处理的问题。先核对原始回答和发布状态，再列出一项优先行动与可检验的停止条件。",
                "对比近 30 天的问题和竞品，核对需求词，选出最需优化的一个问题。", "帮我挑一道最需要优化的题目")){
            assertEquals(PICK_ONE,scope(q,false,true),q);
            assertEquals(REQUEST,scope(q,false,false),q);
        }
    }

    private ResearchTools.Gap gap(long id,int samples,int mentioned,int top3) {
        return new ResearchTools.Gap(id,"",samples,mentioned,top3,Map.of(),Map.of());
    }
    @Test void aggregateByAnswerAndRankMissesUsingTheTask17Snapshot() {
        var data=List.of(gap(13,1,1,1),gap(11,25,4,2),gap(14,1,1,0),gap(12,25,19,12));
        assertEquals(new Summary(4,4,52,25,15,List.of(11L,12L)),summarize(data));
    }

    @Test void emptyAndSingleObservationsDoNotDisplaceRepeatedGaps() {
        assertEquals(new Summary(0,0,0,0,0,List.of()),summarize(List.of()));
        assertEquals(new Summary(2,1,1,0,0,List.of()),summarize(List.of(gap(1,0,0,0),gap(2,1,0,0))));
    }
}
