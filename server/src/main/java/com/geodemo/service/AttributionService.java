package com.geodemo.service;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
public record AttributionService(OrderRepository orders, TaskRepository tasks,
                                 PromptResponseRepository responses, CitationRepository citations) {
    public record Match(Long responseId, String engine, String origin, String url) {}
    public record Report(PublishOrder order, Long questionId, String question, String status,
                         int retests, int links, List<Match> matches) {}

    // Conservative equality. Never collapse two articles just because they share a host.
    static boolean samePage(String a, String b) {
        if (a == null || b == null) return false;
        var forum=CarChannel.forum(a);
        if(forum!=null) return forum.equals(CarChannel.forum(b));
        var carPage=CarChannel.canonical(a);
        if (carPage!=null) return carPage.equals(CarChannel.canonical(b));
        try {
            URI x=URI.create(a.split("#",2)[0]), y=URI.create(b.split("#",2)[0]);
            if (x.getHost()==null || y.getHost()==null) return false;
            if (x.getRawPath().isEmpty()) x=URI.create(x.toString().replaceFirst("(?=\\?|$)","/"));
            if (y.getRawPath().isEmpty()) y=URI.create(y.toString().replaceFirst("(?=\\?|$)","/"));
            return x.equals(y);
        } catch (IllegalArgumentException ignored) { return false; }
    }

    public List<Report> reports(Long brandId) {
        var taskByArticle=tasks.findByBrandIdOrderByIdDesc(brandId).stream()
                .filter(t->t.articleId!=null).collect(Collectors.toMap(t->t.articleId,t->t));
        var answers=responses.findByBrandIdOrderByCollectedAtDesc(brandId).stream()
                .filter(r->!r.demoSeed && r.succeeded()).toList();
        var refs=citations.findByBrandIdOrderByCollectedAtDesc(brandId).stream()
                .collect(Collectors.groupingBy(c->c.responseId));
        List<Report> result=new ArrayList<>();
        for (var order:orders.findByBrandIdOrderByIdDesc(brandId)) {
            if ("本地已发布".equals(order.status) || "已作废".equals(order.status)) continue;
            var task=taskByArticle.get(order.articleId);
            if (task==null) {
                result.add(new Report(order,null,null,"稿件未关联监测任务",0,0,List.of()));
                continue;
            }
            int count=0, links=0;
            var matches=new ArrayList<Match>();
            boolean registered="已登记发布".equals(order.status) && order.publicationUrl!=null && order.resolvedAt!=null;
            if (registered) {
                var baseline=answers.stream().filter(r->task.responseIds.contains(r.id)).toList();
                var after=order.resolvedAt.atZone(ZoneId.systemDefault()).toInstant();
                for (var r:answers) {
                    if (!task.questionId.equals(r.questionId) || !r.collectedAt.isAfter(after)) continue;
                    if (baseline.stream().noneMatch(x->Objects.equals(x.engine,r.engine)
                            && Objects.equals(x.model,r.model) && Objects.equals(x.promptText,r.promptText))) continue;
                    count++;
                    for (var ref:refs.getOrDefault(r.id,List.of())) {
                        links++;
                        if (samePage(order.publicationUrl,ref.url))
                            matches.add(new Match(r.id,r.engine,ref.origin,ref.url));
                    }
                }
            }
            String status=!registered?"待登记发布链接":count==0?"待同条件复测":links==0?"没有链接证据":
                    matches.isEmpty()?"本期链接未匹配":"发现相同链接，请核验";
            result.add(new Report(order,task.questionId,task.question,status,count,links,matches));
        }
        return result;
    }
}
