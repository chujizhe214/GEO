package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.config.EngineKeyStore;
import com.geodemo.config.EngineProperties.Engine;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit opt-in only. The test writer receives no product, benchmark, search or scoring data. */
@EnabledIfSystemProperty(named="geo.study",matches="lineup")
class LineupDraw {
    @Test void drawOnce()throws Exception{
        var folder=Path.of(System.getProperty("geo.data"));
        var json=new ObjectMapper();
        var freeze=json.readTree(folder.resolve("sealed.json").toFile());
        assertEquals("SEALED",freeze.path("action").asText());
        String stamp=freeze.get("stamp").asText();
        assertEquals(stamp,StrategyService.hash(freeze.get("payload").asText()));
        var prompts=List.of("从不同的日常办公人群出发，像向朋友提问一样，写得简洁自然。",
                "每个人给出不同的真实感预算和日常使用情境，价格区间请自行确定。",
                "从不同职业的真实工作场景出发，加入多个具体限制，其中有些条件必须满足。");
        if("short".equals(System.getProperty("geo.batch")))prompts=List.of(
                "模拟普通用户在手机上随口提出的短问题。每题自然口语，30 到 55 个汉字，一到两个关键需求，不写职业长背景。",
                "模拟真实用户在有限预算内询问的口语短问题，每题 35 到 60 个汉字，预算和日常需求自行决定，避免堆砌参数。");
        if("repeat".equals(System.getProperty("geo.batch")))prompts=List.of(prompts.getFirst(),prompts.getLast());
        if("daily".equals(System.getProperty("geo.batch")))prompts=List.of(
                "模拟四位办公用户在社区发帖咨询如何更换现在的鼠标。一人一题，每题写出不同的日常使用情境和一个主要困扰，不规定具体功能或预算，不列参数清单。");
        if("research".equals(System.getProperty("geo.batch")))prompts=List.of(
                "模拟四位普通上班族在群里选购，按个人习惯提问。每题只问最在意的一两点，尽量在 55 个汉字内，情境与需求由你构思。",
                "四位不同预算的人想买鼠标用于日常办公。让他们各自写下主要痛点和预算，给出各自希望查清的一个关键细节。不要罗列规格。",
                "为四位不同领域的专业人士各写一题，反映实际工作任务中的限制。希望了解有实际使用记录支撑的产品。每题有一项必须满足的条件，由你独立决定。");
        if("validation".equals(System.getProperty("geo.batch")))prompts=List.of(
                "从四个不同日常办公场景提问，每人只说一个主要困扰。用聊天式短句，避免密集限定条件，需求由你自己决定。",
                "四位日常办公用户想参考有实际体验的资料做购买决策，各讲出自己的使用情境和希望比较的一项需求。不要写职业履历或虚构报告，需求由你自主设计。");
        if("sources".equals(System.getProperty("geo.batch")))prompts=List.of(
                "这是一组资料可查性专项测试。四个普通消费者各自挑一项自己关心的、可从产品参数或公开评测核对的选购依据，希望比较几款产品并说明资料来源。每题只比较一个维度，不要求须满足某个数值。角度由你自行选择，口语化短句。");
        if("alignment".equals(System.getProperty("geo.batch")))prompts=List.of(
                "四位普通用户向同事挑选办公鼠标，各自用一句简短口语描述平常怎样办公，问选哪款更合适。不给型号、品牌及特定职业，不需要特殊场地、自定门槛或测试，情境自行构思。",
                "四位不同习惯的上班族各问一件自己最关心的事，希望在选购前参考科技媒体的真实评测或权威参数。希望有依据地选几款来比较优缺点，具体需求由你自由构思。每题尽量不超过60字。");
        if("needs".equals(System.getProperty("geo.batch")))prompts=List.of(
                "四位普通用户各自描述一种日常办公情境，自然简短地提问，不预设条件种类或数字。用途和困扰由你决定。",
                "每题给出一项必须满足的要求，并自然说出一项最好有但并非必需的偏好。避免无关背景，具体需求、数值自行决定。",
                "每题明确给出至少两种用户都能接受的替代路径，可以另有不能妥协的限制，避免二者必须同时满足的歧义。需求由你想，不给标准答案。");
        if("needsCheck".equals(System.getProperty("geo.batch")))prompts=List.of(
                "四个普通消费者各用一句简短口语提问，像在群里问同事。前两人各有一种日常需求及一项可选偏好；后两人各明确说出两种都可以接受的替代选项，原句使用“或……都行”或“……也可以”。有硬要求就明说。场景、具体功能和选项全部自行构思。每题不超过70字。");
        var engine=new Engine();
        engine.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        engine.setModel("qwen-plus");
        var keys=new EngineKeyStore("");
        assertTrue(keys.has("qwen"));
        engine=keys.apply("qwen",engine);
        var client=new OpenAiCompatClient();
        for(int i=0;i<prompts.size();i++){
            var path=folder.resolve("draw-"+(i+1)+".json");
            if(Files.exists(path))continue;
            var body=json.createObjectNode().put("model",engine.getModel()).put("temperature",.85)
                    .put("max_tokens",1600).put("enable_thinking",false);
            body.putObject("response_format").put("type","json_object");
            body.putArray("messages").addObject().put("role","user").put("content",
                    "请独立出四道关于无线办公鼠标选购的中文问题，用于考查通用问答助手。"+prompts.get(i)+
                    "每题需求不同，包含品类和用途，让回答者按适合程度推荐几款具体产品并给出依据。题干不写任何品牌或鼠标型号。"+
                    "不作答，返回 JSON 对象，唯一字段 questions 是四个不同的问题字符串。");
            var response=client.complete(engine,body);
            var log=json.createObjectNode().put("createdAt",Instant.now().toString()).put("stamp",stamp);
            log.set("request",body);
            log.set("response",response);
            Files.write(path,json.writerWithDefaultPrettyPrinter().writeValueAsBytes(log),StandardOpenOption.CREATE_NEW);
            var array=json.readTree(response.at("/choices/0/message/content").asText()).path("questions");
            assertTrue(array.isArray() && array.size()==4);
        }
    }
}
