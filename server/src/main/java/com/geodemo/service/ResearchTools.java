package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

import static com.geodemo.service.AgentService.Evidence;

@Service
public record ResearchTools(QuestionRepository questions, PromptResponseRepository responses, BrandRepository brands,
                            CitationRepository citations, KnowledgeRepository knowledge, TaskRepository tasks,
                            ArticleRepository articles, PublicationRepository pages, ExperimentRepository experiments,
                            LocalIndex index, ObjectMapper json) {
    public List<PromptResponse> recent(Long brand) {
        var since=Instant.now().minus(Duration.ofDays(30));
        return responses.findByBrandIdOrderByCollectedAtDesc(brand).stream()
                .filter(r->!r.demoSeed && r.succeeded() && r.collectedAt.isAfter(since)).toList();
    }

    public record Gap(Long questionId,String text,int samples,int mentioned,int top3,
                      Map<String,Long> competitors,Map<String,Long> byEngine) {}

    public List<Gap> gaps(Long brand) {
        return allGaps(brand).stream().limit(30).toList();
    }

    List<Gap> allGaps(Long brand) {
        var results=recent(brand);
        var peers=brands.findByCompetitorOf(brand);
        var gaps=new ArrayList<Gap>();
        for (var q:questions.findByBrandIdOrderByIdAsc(brand)) {
            var rows=results.stream().filter(r->q.id.equals(r.questionId)).toList();
            var stats=Exposure.from(rows);
            var counts=new LinkedHashMap<String,Long>();
            for (var peer:peers) {
                var aliases=CollectionService.aliasesOf(peer);
                counts.put(peer.name,rows.stream().filter(r->AnswerAnalyzer.analyze(r.rawAnswer,aliases).mentioned).count());
            }
            gaps.add(new Gap(q.id,q.text,rows.size(),(int)stats.hits(),(int)rows.stream().filter(r->r.mentioned() && r.mentionRank!=null
                    && r.mentionRank>0 && r.mentionRank<=3).count(),counts,
                    rows.stream().collect(Collectors.groupingBy(r->r.engine,Collectors.counting()))));
        }
        gaps.sort(Comparator.comparingDouble(g->g.samples==0 ? 2.0 : (double)g.mentioned/g.samples));
        return gaps;
    }

    public record Term(String term,int brandAnswers,int peerAnswers,String status,List<String> brandRefs,List<String> peerRefs,List<String> examples) {}

    public List<Term> checkTerms(Long brand,String terms) {
        var self=CollectionService.aliasesOf(brands.findById(brand).orElseThrow());
        var peers=brands.findByCompetitorOf(brand).stream().flatMap(p->CollectionService.aliasesOf(p).stream()).toList();
        return compareTerms(recent(brand),self,peers,terms);
    }

    static List<Term> compareTerms(List<PromptResponse> rows,List<String> self,List<String> peers,String terms) {
        var result=new ArrayList<Term>();
        for (var term:Arrays.stream(terms.split("[,，、;；]")).map(String::strip)
                .filter(t->t.length()>=2 && t.length()<=16).distinct().limit(8).toList()) {
            int ours=0, others=0;
            var examples=new ArrayList<String>();
            var brandRefs=new ArrayList<String>();
            var peerRefs=new ArrayList<String>();
            for (var r:rows) {
                boolean foundSelf=false,foundPeer=false;
                for (var line:r.rawAnswer.lines().toList()) {
                    if (!line.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT))) continue;
                    var a=AnswerAnalyzer.analyze(line,self);
                    var b=AnswerAnalyzer.analyze(line,peers);
                    if (a.mentioned==b.mentioned || (a.rank<=0 && b.rank<=0)) continue;
                    if (a.mentioned) foundSelf=true; else foundPeer=true;
                    if (examples.size()<8) examples.add((a.mentioned?"本品牌":"竞品")+" · A"+r.id+" · Q"+r.questionId+" · "+clip(line.strip(),280));
                }
                if (foundSelf) { ours++; brandRefs.add("A"+r.id); }
                if (foundPeer) { others++; peerRefs.add("A"+r.id); }
            }
            String status=ours==0 ? (others>0 ? "仅竞品命中" : "暂无证据") : (others>0 ? "均有命中" : "仅本品牌命中");
            result.add(new Term(term,ours,others,status,brandRefs,peerRefs,examples));
        }
        return result;
    }

    public Map<String,Evidence> answers(Long brand,long question) {
        var result=new LinkedHashMap<String,Evidence>();
        var selected=recent(brand).stream().filter(r->r.questionId==question).limit(6).toList();
        for (var r:selected) {
            result.put("A"+r.id,new Evidence("回答原文",r.id,r.engine+" · "+r.collectedAt+" · "+r.promptText,
                    clip(r.rawAnswer,1400)));
            citations.findByResponseId(r.id).stream().filter(c->"CITED".equals(c.origin)).limit(4).forEach(c->
                    result.put("S"+c.id,new Evidence("A"+r.id+" 的模型标注",c.id,c.title,clip(c.snippet,200),c.url)));
        }
        return result;
    }

    public Map<String,Evidence> library(Long brand,String query) {
        var data=index.corpus(brand);
        for (var k:knowledge.findByBrandIdOrderByIdAsc(brand))
            data.add(new LocalIndex.Passage("K"+k.id,k.title,k.sourceUrl,"KB",k.excerpt));
        var result=new LinkedHashMap<String,Evidence>();
        index.search(query,data).stream().limit(6).forEach(h->{
            var p=h.passage();
            String category=switch(p.kind()) {
                case "KB" -> "品牌资料";
                case "LOCAL" -> "本地已发布";
                case "CITED" -> "模型标注来源";
                default -> "搜索候选";
            };
            result.put(p.key(),new Evidence(category+" · 相似度 "+Math.round(h.score()*1000)/1000.0,
                    Long.valueOf(p.key().substring(1)),p.title(),clip(p.text(),620),p.url()));
        });
        return result;
    }

    public Object pipeline(Long brand) {
        return Map.of("tasks",tasks.findByBrandIdOrderByIdDesc(brand).stream().limit(12).toList(),
                "articles",articles.findByBrandIdOrderByIdAsc(brand).stream()
                        .sorted(Comparator.comparing((Article a)->a.id).reversed()).limit(12)
                        .map(a->Map.of("id",a.id,"title",a.title,"status",a.status)).toList(),
                "localPages",pages.findByBrandIdOrderByIdDesc(brand).stream().limit(12)
                        .map(p->Map.of("id",p.id,"article",p.articleId,"title",p.title,"url",p.path())).toList());
    }

    static String clip(String text,int max) {
        return text==null ? "" : text.length()<=max ? text : text.substring(0,max)+"…";
    }

    public record Outcome(boolean mentioned,Integer rank,boolean retrieved,boolean cited) {
        static Outcome from(LabService.Arm arm) {
            return new Outcome(arm.mentioned(), arm.rank(), arm.retrievedTarget(), arm.citedTarget());
        }
    }
    public record Comparison(Long id,Long questionId,String question,String target,boolean reused,
                             Outcome before,Outcome after,List<String> citations) { }

    public List<Comparison> experiments(Long brand) throws Exception {
        var result=new ArrayList<Comparison>();
        for (var r:experiments.findTop20ByBrandIdOrderByIdDesc(brand).stream().limit(6).toList()) {
            var s=json.readValue(r.snapshot,LabService.Snapshot.class);
            result.add(new Comparison(r.id,r.questionId,s.question(),s.target(),s.reused(),Outcome.from(s.before()),
                    Outcome.from(s.after()),s.after().cited()));
        }
        return result;
    }
}
