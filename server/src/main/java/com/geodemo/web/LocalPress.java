package com.geodemo.web;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.service.WorkspaceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

@RestController
public class LocalPress {
    private final PublicationRepository publications;
    private final ArticleRepository articles;
    private final OrderRepository orders;
    private final WorkspaceAccess access;
    private final String base;

    public LocalPress(PublicationRepository publications, ArticleRepository articles, OrderRepository orders,
                      WorkspaceAccess access, @org.springframework.beans.factory.annotation.Value("${server.port:8080}") int port) {
        this.publications = publications;
        this.articles = articles;
        this.orders = orders;
        this.access = access;
        this.base = "http://127.0.0.1:" + port;
    }

    public record Publish(Long brandId, Long articleId, String updatedAt) {}

    @PostMapping("/api/orders/local")
    @Transactional
    public Publication publish(@RequestBody Publish request) {
        var operator = access.requireBrand(request.brandId);
        var article = articles.findForUpdate(request.articleId, request.brandId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "稿件不存在"));
        if (!Article.APPROVED.equals(article.status) || article.reviewedBy == null
                || article.reviewedBy.equals(article.createdBy) || !Objects.equals(request.updatedAt, article.updatedAt)
                || !"text".equals(article.contentFormat) || article.content == null || article.content.isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请确认最新纯文本稿件已由另一人审核通过");
        }
        var existing = publications.findByArticleId(article.id);
        if (existing.isPresent()) return existing.get();
        var page = new Publication();
        page.articleId = article.id;
        page.brandId = article.brandId;
        page.title = article.title;
        page.body = article.content;
        publications.save(page);
        var order = new PublishOrder("LOCAL-" + page.id, page.title, "智行观察 · 本机", "本地已发布", 0);
        order.brandId = article.brandId;
        order.articleId = article.id;
        order.createdBy = order.resolvedBy = operator.username;
        order.resolvedAt = LocalDateTime.now();
        order.publicationUrl = base + page.path();
        order.resolutionNote = "本地站点已生成页面，仅参与本地检索实验";
        page.orderId = orders.save(order).id;
        return page;
    }

    @GetMapping(value="/read", produces="text/html;charset=UTF-8")
    public String index(@RequestParam(defaultValue="") String q) {
        String query = q.strip().toLowerCase(Locale.ROOT);
        var pages = publications.findAllByOrderByIdDesc().stream()
                .filter(p -> (p.title+" "+p.body).toLowerCase(Locale.ROOT).contains(query)).toList();
        var html = new StringBuilder("<section><small>独立观察　 /　 本机出版</small><h1>从提问到选车</h1>"
                + "<form action='/read'><input aria-label='检索文章' name='q' placeholder='搜索车型、场景或关键词' value='"
                + esc(q) + "'><button>搜索</button></form></section><p>共 " + pages.size() + " 篇文章</p>");
        for (var p: pages) html.append("<article><small>").append(date(p)).append("</small><h2><a href='")
                .append(p.path()).append("'>").append(esc(p.title)).append("</a></h2><p>")
                .append(esc(p.body.substring(0,Math.min(130,p.body.length())))).append("</p><a href='")
                .append(p.path()).append("'>阅读全文 →</a></article>");
        return layout("智行观察", html.toString());
    }

    @GetMapping(value="/read/{id}", produces="text/html;charset=UTF-8")
    public String detail(@PathVariable Long id) {
        var page = publications.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        // Escape non-link text separately. No author-supplied HTML is rendered.
        var output = new StringBuilder();
        var links = Pattern.compile("https?://[a-zA-Z0-9./_?&=%#~+:-]+").matcher(page.body);
        int pos=0;
        while (links.find()) {
            output.append(esc(page.body.substring(pos,links.start())));
            String url = esc(links.group());
            output.append("<a rel='noreferrer nofollow' href='").append(url).append("'>").append(url).append("</a>");
            pos=links.end();
        }
        output.append(esc(page.body.substring(pos)));
        return layout(page.title,"<article><small>" + date(page) + "　/　AI 辅助编辑</small><h1>" + esc(page.title)
                + "</h1><div>" + output + "</div></article><a href='/read'>← 查看全部文章</a>");
    }

    @GetMapping(value="/sitemap.xml",produces="application/xml;charset=UTF-8")
    public String sitemap() {
        var xml = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?><urlset xmlns='http://www.sitemaps.org/schemas/sitemap/0.9'><url><loc>"
                + base + "/read</loc></url>");
        for (var p: publications.findAllByOrderByIdDesc())
            xml.append("<url><loc>").append(base).append(p.path()).append("</loc><lastmod>")
                    .append(p.publishedAt).append("</lastmod></url>");
        return xml.append("</urlset>").toString();
    }

    private static String date(Publication p) {
        return p.publishedAt.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString();
    }
    private static String esc(String s) { return HtmlUtils.htmlEscape(s,"UTF-8"); }
    private static String layout(String title, String content) {
        return "<!doctype html><html lang='zh-CN'><meta charset='UTF-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>"
            + esc(title) + "</title>" + """
            <style>
            body{max-width:760px;margin:auto;padding:22px;background:#f6f7f3;color:#142e31;font:16px/1.9 system-ui}
            header,footer{padding:15px 0;border-bottom:2px solid #193e40;display:flex;align-items:center;justify-content:space-between}
            b{font-size:24px;letter-spacing:3px}a{color:#126858;text-underline-offset:5px}h2 a,header a{text-decoration:none;color:inherit}
            article,section{margin:24px 0;padding:clamp(18px,5vw,42px);background:white;border-radius:10px}
            h1{font:700 clamp(26px,5vw,40px)/1.4 serif;margin:14px 0 28px}div{white-space:pre-wrap;overflow-wrap:anywhere;line-height:2.1}
            footer,small,p{color:#566c6c}footer{margin-top:38px;border-top:1px solid #bccac4;border-bottom:0;font-size:13px}
            form{display:flex}input,button{font:inherit;padding:8px 14px;border:1px solid #2c6257}
            input{flex:1;min-width:0}button{background:#165647;color:white;cursor:pointer}
            </style><header><a href="/read"><b>智行观察</b></a><small>汽车 · 消费研究</small></header><main>
            """ + content + "</main><footer>本机独立内容站 · 与所述品牌无隶属关系<a href='/sitemap.xml'>站点地图</a></footer></html>";
    }
}
