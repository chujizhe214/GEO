package com.geodemo.service;

import com.geodemo.domain.Article;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import java.time.ZoneId;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import static com.geodemo.service.FieldService.require;

@Service
public record FieldArticle(FieldRepository fields, RewriteRepository rewrites, ArticleRepository articles,
                           RewriteService service) {
    static String html(String value) { return HtmlUtils.htmlEscape(value,"UTF-8"); }
    public String render(Long brand,Long id) throws java.io.IOException {
        var field=fields.findByIdAndBrandId(id,brand).orElseThrow();
        require(field.rewriteId!=null,"请先完成改稿");
        var study=rewrites.findByIdAndBrandId(field.rewriteId,brand).orElseThrow();
        require(study.articleId!=null,"请先将改稿转存并审核");
        var article=articles.findByIdAndBrandId(study.articleId,brand).orElseThrow();
        require(Article.APPROVED.equals(article.status),"仅可导出已通过审核的稿件");
        var data=service.report(study);
        String body=article.content.split("\n\n资料说明\n",2)[0].strip();
        var appendix=new StringBuilder();
        var keys=RewriteService.references(body);
        var numbers=new LinkedHashMap<String,Integer>();
        for (String k:keys) {
            var q=data.dossier.excerpts().stream().filter(e->e.id().equals(k)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("存在未核实的引文"));
            var source=data.dossier.sources().stream().filter(s->s.id().equals(q.source())).findFirst().orElseThrow();
            require(AuthoritySearch.allowed(source.url()),"引文地址不符合来源要求");
            if(!numbers.containsKey(source.id())) {
                int no=numbers.size()+1;
                numbers.put(source.id(),no);
                appendix.append("<a id=\"d").append(no).append("\" href=\"").append(html(source.url()))
                        .append("\" rel=\"noopener noreferrer\">[").append(no).append("] ")
                        .append(html(source.publisher()+" · "+source.title()+" · "+source.date())).append("</a>");
            }
        }
        require(!keys.isEmpty(),"没有可核查的来源");
        var result=new StringBuilder();
        var markers=Pattern.compile("(?:\\[F\\d+])+");
        for (var paragraph:body.split("\\n\\s*\\n")) {
            String rendered=markers.matcher(html(paragraph)).replaceAll(match->{
                var ids=RewriteService.references(match.group());
                var links=new LinkedHashSet<String>();
                for (var quote:data.dossier.excerpts()) if (ids.contains(quote.id())) {
                    int n=numbers.get(quote.source());
                    links.add("<a href=\"#d"+n+"\">["+n+"]</a>");
                }
                return "<sup>"+String.join("",links)+"</sup>";
            });
            result.append("<p>").append(rendered).append("</p>");
        }
        try (var input=FieldArticle.class.getResourceAsStream("/field-article.html")) {
            return new String(Objects.requireNonNull(input).readAllBytes(),StandardCharsets.UTF_8)
                    .replace("@@DATE@@",article.reviewedAt.atZone(ZoneId.systemDefault()).toLocalDate().toString())
                    .replace("@@SOURCES@@",appendix).replace("@@TITLE@@",html(article.title)).replace("@@BODY@@",result);
        }
    }
}
