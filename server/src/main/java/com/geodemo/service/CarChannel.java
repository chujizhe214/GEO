package com.geodemo.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.security.MessageDigest;
import java.util.HexFormat;

import static com.geodemo.service.FieldService.require;

/** One public article per ID. Keep mobile/desktop citations comparable without accepting arbitrary fetch URLs. */
final class CarChannel {
    private static final Pattern LINK=Pattern.compile(
            "https://chejiahao\\.(?:m\\.)?autohome\\.com\\.cn/info/([1-9][0-9]{0,17})/?(?:[?#][^\\s]*)?");
    private CarChannel() {}
    static String canonical(String url) {
        if (url==null) return null;
        var match=LINK.matcher(url.strip());
        return match.matches() ? "https://chejiahao.autohome.com.cn/info/"+match.group(1) : null;
    }

    // Forum URLs identify a thread by its numeric ID. Only accept page one on known hosts.
    private static final Pattern FORUM=Pattern.compile(
            "https://(club\\.autohome\\.com\\.cn|club\\.m\\.autohome\\.com\\.cn)/bbs/thread/([0-9a-f]{16})/([1-9][0-9]{4,15})-1\\.html(?:[?#][^\\s]*)?");
    static String forum(String address) {
        if(address==null) return null;
        var m=FORUM.matcher(address.strip());
        if(!m.matches()) return null;
        return "https://club.autohome.com.cn/bbs/thread/"+m.group(2)+"/"+m.group(3)+"-1.html";
    }

    record ForumProof(String url,String title,String body,java.time.Instant checkedAt,String listing,int http) {}
    static String checkProof(ForumProof proof,Submission expected) throws Exception {
        require(proof!=null && forum(proof.url)!=null && proof.http==200 && proof.checkedAt!=null
                && !proof.checkedAt.isAfter(java.time.Instant.now()) && proof.title!=null && proof.title.contains("YU7")
                && proof.body!=null && proof.body.length()<=6000 && proof.body.contains("AI")
                && "https://club.autohome.com.cn/bbs/brand-489-c-7793-1.html?orderby=dateline&qaType=-1".equals(proof.listing),
                "缺少论坛公开列表和匿名正文核验记录");
        String body=expected.body.split("\n\n资料来源\n",2)[0];
        require(!body.isBlank() && FieldService.normalized(proof.body).contains(FieldService.normalized(body)),
                "论坛正文与审核稿不符");
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(proof.body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    record Submission(String title,String body) {}
    static Submission submission(String html) {
        var doc=Jsoup.parse(html);
        var body=doc.select("[data-article] p").stream().map(p->p.text()).collect(Collectors.joining("\n\n"));
        var sources=doc.select("#sources a").stream().map(a->a.text()+"\n"+a.attr("href")).collect(Collectors.joining("\n"));
        require(!body.isBlank() && !sources.isBlank(),"缺少正文或引文");
        return new Submission(doc.selectFirst("h1").text(),body+"\n\n资料来源\n"+sources+"\n\n"
                +doc.select("#sources p").text()+"\n本文由 AI 辅助撰写。");
    }

    static boolean matches(Document doc,Submission expected) {
        var story=doc.selectFirst("#parent-container [class*=Article_Wrap_Box]");
        if(story==null || !FieldService.normalized(doc.title().split("_车家号",2)[0]).equals(FieldService.normalized(expected.title))) return false;
        String body=expected.body.split("\n\n资料来源\n",2)[0];
        return !body.isBlank() && FieldService.normalized(story.text()).contains(FieldService.normalized(body));
    }

    static String verify(String url,Submission expected) throws Exception {
        String link=canonical(url);
        require(link!=null,"请粘贴车家号文章的 HTTPS 正文链接");
        var response=Jsoup.connect(link).userAgent("GEO-Research/1.0").timeout(15000).maxBodySize(2000000)
                .followRedirects(false).ignoreHttpErrors(true).execute();
        require(response.statusCode()==200,"车家号匿名访问返回 HTTP "+response.statusCode()+"，未登记");
        var bytes=response.bodyAsBytes();
        require(matches(response.parse(),expected),"标题或正文与审核稿不一致，或平台未返回可读正文，未登记");
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
