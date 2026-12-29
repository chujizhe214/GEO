package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DefenseTest {
    @Test void onlyOneArticleOnTheAllowedHosts() {
        String url="https://chejiahao.autohome.com.cn/info/26764687";
        assertTrue(AttributionService.samePage(url,"https://chejiahao.m.autohome.com.cn/info/26764687#pvareaid=6826274"));
        assertTrue(AttributionService.samePage(url,url+"?source=share"));
        assertFalse(AttributionService.samePage(url,url+"1"));
        for (String bad:List.of("http://chejiahao.autohome.com.cn/info/26764687",
                "https://chejiahao.autohome.com.cn.example.org/info/26764687",url+"/../1",url+"%2f1",
                "https://chejiahao.autohome.com.cn@localhost/info/26764687","https://127.0.0.1/info/1")) {
            assertNull(CarChannel.canonical(bad));
        }
    }

    @Test void rejectPageWithOnlySharedTitleOrUnrelatedText() {
        var expected=new CarChannel.Submission("标题","第一段[1]\n\n第二段\n\n资料来源\n出处");
        String source="<title>标题_车家号_汽车之家</title><div id='parent-container'>"
                +"<div class='style_Article_Wrap_Box__abc'><p>第一段[1]</p><p>第二段</p></div></div>";
        assertTrue(CarChannel.matches(Jsoup.parse(source),expected));
        assertFalse(CarChannel.matches(Jsoup.parse(source.replace("第二段","其他内容")),expected));
        assertFalse(CarChannel.matches(Jsoup.parse(source.replace("标题","其他题目")),expected));
        assertFalse(CarChannel.matches(Jsoup.parse(source.replace("parent-container","related")),expected));
    }

    @Test void submissionContainsOnlyApprovedCopyAndReferences() {
        var s=CarChannel.submission("<h1>题目</h1><aside>界面</aside><article data-article><p>内容<sup>[1]</sup></p></article>"
                +"<section id=sources><a href='https://www.xiaomiev.com/yu7'>[1] 来源</a><p>说明</p></section>");
        assertEquals("题目",s.title());
        assertTrue(s.body().startsWith("内容[1]\n\n资料来源\n[1] 来源\nhttps://www.xiaomiev.com/yu7"));
        assertTrue(s.body().contains("AI 辅助"));
        assertFalse(s.body().contains("界面"));
    }

    @Test void transcriptCannotCloseScript() throws Exception {
        var mapper=new ObjectMapper();
        var data=List.of("</script><img onerror='oops'> & 文字");
        var escaped=DefenseService.safeJson(mapper.writeValueAsString(data));
        assertFalse(escaped.contains("<"));
        assertEquals(data,mapper.readValue(escaped,List.class));
    }

    @Test void forumLinkRequiresExactThreadAndHost() {
        var url="https://club.autohome.com.cn/bbs/thread/151a8e7c47082d2d/117057970-1.html";
        assertTrue(AttributionService.samePage(url,url+"?from=share#top"));
        assertTrue(AttributionService.samePage(url,url.replace("club.","club.m.")));
        assertFalse(AttributionService.samePage(url,url.replace("970","971")));
        assertFalse(AttributionService.samePage(url,url.replace("-1.html","-2.html")));
        assertNull(CarChannel.forum(url.replace(".cn/",".cn.example.org/")));
        assertNull(CarChannel.forum(url.replace("/thread/","/thread/../")));
    }
}
