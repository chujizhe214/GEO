package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.io.IOException;
import java.net.URI;
import java.time.*;
import java.util.*;
import static com.geodemo.service.LocalIndex.*;
import static com.geodemo.service.RewriteService.*;

@Service
public record StrategyBuilder(RewriteService rewrite, FieldRepository fields, PromptResponseRepository answers,
                              CitationRepository citations, LabService lab, ObjectMapper json) {
    public record Page(String title,String url) {}
    public record Observation(long id,String mode,String day,List<Integer> refs) {}
    public record Fact(String id,String title,String excerpt,String url,String publisher,String date,
                       String sha256,Instant fetchedAt,List<String> terms) {}
    public record Choice(int version,boolean entered,boolean cited,boolean vehicle,Integer rank,int evidence,String reason) {}
    public record Plan(String vehicle,String target,String main,String control,String forumTitle,int k,
                       String baselineTitle,String candidateTitle,int version,List<Choice> choices,
                       List<Passage> corpus,List<Passage> baseline,List<Passage> candidate,
                       List<Fact> facts,List<String> gaps,List<String> unknown,List<String> aliases,
                       List<String> prompts,List<Page> pages,List<Observation> observations,
                       String instruction,List<String> trace) {}
    static void require(boolean ok,String reason) {
        if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT,reason);
    }
    static boolean web(String url) {
        try {
            var u=URI.create(url);
            return Set.of("https","http").contains(u.getScheme()) && u.getHost()!=null && u.getUserInfo()==null;
        } catch (RuntimeException ex) { return false; }
    }
    // Resolve only the original, brand-owned source IDs. Never add the tested question to this corpus.
    private List<Passage> corpus(Long brand,List<String> keys) {
        require(keys!=null && !keys.isEmpty() && keys.stream().allMatch(k->k.matches("S[0-9]+")),
                "需要仅含可追溯网页摘录的改稿实验，当前版本含未冻结的本地页面");
        var notes=citations.findAllById(keys.stream().map(k->Long.valueOf(k.substring(1))).toList());
        var ids=notes.stream().map(c->c.responseId).distinct().toList();
        var valid=new HashSet<Long>();
        for(var a:answers.findAllById(ids))if (brand.equals(a.brandId)&&!a.demoSeed&&a.succeeded())valid.add(a.id);
        var map=new HashMap<String,Passage>();
        for(var c:notes) if(brand.equals(c.brandId) && valid.contains(c.responseId) && web(c.url)
                && c.snippet!=null && !c.snippet.isBlank() && Set.of("CITED","SEARCH_RESULT").contains(c.origin))
            map.put("S"+c.id,LocalIndex.source(c));
        require(map.size()==keys.size(),"历史语料缺失、重复或包含非真实记录，不能冻结");
        return keys.stream().map(map::get).toList();
    }

    private static Map<String,Fact> verified(AuthoritySearch.Dossier doc,String vehicle,String site) {
        var facts=new LinkedHashMap<String,Fact>();
        for(var quote:doc.excerpts()) {
            var src=doc.sources().stream().filter(s->s.id().equals(quote.source())).findFirst().orElseThrow();
            if (!(site==null?AuthoritySearch.allowed(src.url()):WorkspaceEvidence.acceptable(site,src.url())) || !"已取原文".equals(src.status()) ||
                    src.sha256()==null || !src.sha256().matches("[a-fA-F0-9]{64}") || quote.excerpt().isBlank())continue;
            var excerpt=quote.excerpt().strip();
            String caption=quote.terms().isEmpty()?src.title():String.join("、",quote.terms());
            facts.put(quote.id(),new Fact(quote.id(),vehicle+" · "+caption,excerpt,src.url(),src.publisher(),
                    src.date(),src.sha256(),src.fetchedAt(),quote.terms()));
        }
        return facts;
    }
    static List<Choice> evaluate(Log log, Map<String,Fact> sources,String vehicle) {
        var choices=new ArrayList<Choice>();
        // Only exploration answers may select a version. Validation and teacher questions are unavailable here.
        for(var t:log.trials)if(t.repeat()==0)for(var s:t.scores()) {
            if(s.version()<1)continue;
            var d=log.drafts.get(s.version());
            if(d.review()==null || d.review().isBlank() || d.refs().isEmpty() || !sources.keySet().containsAll(d.refs())
                    || !s.answer().invalid().isEmpty())continue;
            var names=log.aliases==null?StrategyPolicy.legacyNames(vehicle):log.aliases;
            boolean seen=StrategyPolicy.hasVehicle(s.answer().answer(),vehicle,names);
            Integer pos=StrategyPolicy.vehicleRank(s.answer(),vehicle,names);
            String reason=s.position()==0?"未进入检索前列":!s.answer().citedTarget()?"入选但未引用":
                    !seen?"有引用，未提及产品":pos==null?"提及产品，未列位":"产品第 "+pos+" 位";
            choices.add(new Choice(s.version(),s.position()>0,s.answer().citedTarget(),seen,pos,d.refs().size(),reason));
        }
        return choices;
    }
    static Choice choose(List<Choice> choices) {
        require(!choices.isEmpty(),"缺少经复核且有可追溯原文的探索版本");
        return choices.stream().max(Comparator.comparing(Choice::entered).thenComparing(Choice::cited)
                .thenComparing(Choice::vehicle).thenComparingInt(c->c.rank()==null?-100:-c.rank())
                .thenComparingInt(Choice::evidence).thenComparingInt(Choice::version)).orElseThrow();
    }
    public Plan freeze(RewriteStudy study) throws IOException {
        require("已完成".equals(study.status),"请选择已完成的循证改写实验");
        final Long brand=study.brandId;
        var log=rewrite.report(study);
        var corpus=corpus(brand,log.corpus);
        require(log.dossier!=null && log.drafts.size()>=2,"本次改写没有完整证据");
        var verified=verified(log.dossier,study.vehicle,log.site);
        var choices=evaluate(log,verified,study.vehicle);
        var choice=choose(choices);
        var d=log.drafts.get(choice.version());
        var facts=classify(study.vehicle,d.refs().stream().distinct().map(verified::get).toList(),new HashSet<>(d.refs()));
        require(!facts.isEmpty(),"缺少同一产品的可核验证据");
        var unknown=log.gaps.stream().filter(g->facts.stream().noneMatch(f->f.terms.contains(g))).toList();
        var baseline=segments(log,study.publicationId,log.drafts.getFirst());
        var optimized=new ArrayList<>(segments(log,study.publicationId,d));
        // Different passages share a document ID. Only one snippet may compete for a place in Top K.
        for (var f:facts) {
            optimized.add(new Passage(log.target,f.title,f.url,"SOURCE",
                    f.publisher+" · "+f.date+"\n"+f.excerpt));
        }
        var history=new LinkedHashSet<String>();
        for(var q:lab.questions().findByBrandIdOrderByIdAsc(brand))history.add(q.text);
        for(var t:log.trials)history.add(t.question());
        var pages=new ArrayList<Page>();
        var observations=new ArrayList<Observation>();
        String original=log.drafts.getFirst().title();
        long minId=0;
        for(var field:fields.findTop8ByBrandIdOrderByIdDesc(brand)) {
            if (!study.id.equals(field.rewriteId) || field.snapshot==null)continue;
            var snapshot=json.readTree(field.snapshot);
            if(!snapshot.path("forumTitle").asText("").isBlank())original=snapshot.get("forumTitle").asText();
            minId=snapshot.path("carRows").findValues("id").stream().mapToLong(v->v.asLong()).min().orElse(0);
            break;
        }
        loadPages(study,minId,pages,observations);
        var names=log.aliases==null?CollectionService.aliasesOf(lab.brands().findById(brand).orElseThrow()):log.aliases;
        var trace=List.of("监测 · "+observations.size()+" 条双平台联网回答，按完整网址整理 "+pages.size()+" 个来源",
                "诊断 · 改稿使用的需求词为 "+String.join("、",log.gaps),
                "选择 · 仅按探索阶段的入选、引用、产品出现、排名和证据数选择 V"+d.version()+"。"+choice.reason(),
                "知识整理 · 去重后 "+facts.size()+" 条带来源的摘录与改稿共用一个检索名额",
                "冻结 · "+corpus.size()+" 条真实摘录，前 "+study.topK+" 条送入模型。此后不以盲题改稿或调参");
        return new Plan(study.vehicle,log.target,log.main,log.control,original,study.topK,
                log.drafts.getFirst().title(),d.title(),d.version(),choices,corpus,baseline,optimized,facts,log.gaps,
                unknown,names,List.copyOf(history),pages,observations,LabService.INSTRUCTION,trace);
    }
    static final List<String> TAGS=List.of("转向","盲区影像","后视镜","激光雷达","辅助驾驶","摄像头","选装","充电桩","快充","续航","后排","前备箱","座椅","储物","定价","维修","泊车","覆盖范围");
    static boolean differentModel(String vehicle,String text) {
        return ("YU7".equals(vehicle)&&StrategyPolicy.hasVehicle(text,"SU7"))||
               ("SU7".equals(vehicle)&&StrategyPolicy.hasVehicle(text,"YU7"));
    }
    static List<Fact> classify(String vehicle, Collection<Fact> all, Set<String> prev) {
        var out=new ArrayList<Fact>();
        var unique=new HashSet<String>();
        for(var fact:all){
            if(differentModel(vehicle,fact.excerpt)||!unique.add(StrategyPolicy.normalize(fact.excerpt)))continue;
            var tags=new LinkedHashSet<>(fact.terms);
            if(!StrategyPolicy.legacyNames(vehicle).isEmpty())for(var term:TAGS)if(fact.excerpt.contains(term))tags.add(term);
            if(tags.isEmpty()&&!prev.contains(fact.id))continue;
            if(!prev.contains(fact.id)&&!fact.url.toLowerCase(Locale.ROOT).contains(vehicle.toLowerCase(Locale.ROOT))&&
                    !StrategyPolicy.hasVehicle(fact.excerpt,vehicle))continue;
            String title=tags.isEmpty()?fact.title:vehicle+" · "+String.join("、",tags);
            out.add(new Fact(fact.id,title,fact.excerpt,fact.url,fact.publisher,fact.date,fact.sha256,fact.fetchedAt,List.copyOf(tags)));
        }
        return out;
    }

    // A failed observation becomes development data. Preserve the original sections and add only
    // extractive, source-labelled passages. No test question or answer is copied into the index.
    public Plan refine(Plan previous,RewriteStudy study,List<StrategyTrial> runs) throws IOException {
        var log=rewrite.report(study);
        var facts=classify(previous.vehicle,verified(log.dossier,previous.vehicle,log.site).values(),
                new HashSet<>(log.drafts.get(previous.version).refs()));
        require(!facts.isEmpty(),"缺少可核验的同产品资料，保留基线");
        var newPassages=new ArrayList<>(segments(log,study.publicationId,log.drafts.get(previous.version)));
        for(var f:facts){
            var title=f.title+" · "+f.publisher;
            var time=f.excerpt.contains("定价")?"发布时资料，不能当作现价。":"";
            newPassages.add(new Passage(previous.target,title,f.url,"SOURCE",
                    StrategyPolicy.label(previous)+"　"+f.date+"　"+time+f.excerpt));
        }
        var feedback=runs.stream().filter(t->t.question!=null&&t.independent&&"完成".equals(t.status)).toList();
        boolean lost=false;
        for(var row:feedback){
            var result=json.readTree(row.snapshot);
            if(result.path("before").path("position").asInt()>previous.k)continue;
            if(result.path("after").path("position").asInt()>previous.k)lost=true;
        }
        if(lost)newPassages.addAll(previous.baseline);
        require(!previous.candidate.equals(newPassages),"这批证据无法生成其他版本，请先运行新的循证改写");
        var prompts=new LinkedHashSet<>(previous.prompts);
        feedback.forEach(t->prompts.add(t.question));
        var unknown=previous.gaps.stream().filter(g->facts.stream().noneMatch(f->f.terms.contains(g))).toList();
        var trace=new ArrayList<>(previous.trace.subList(0,3));
        trace.add("回退复盘 · "+feedback.size()+" 条历史盲题转为开发样本，不再用于新题计分");
        trace.add("知识重建 · 从同一批原文提取 "+facts.size()+" 条带标签证据，剔除跨产品片段。"+(lost?"检测到检索退化，增加原稿段落作为后备。":""));
        trace.add("再次冻结 · 不改变对照组、检索数量与模型指令，同一目标页仍只占一个名额");
        return new Plan(previous.vehicle,previous.target,previous.main,previous.control,previous.forumTitle,previous.k,
                previous.baselineTitle,previous.candidateTitle,previous.version,previous.choices,previous.corpus,previous.baseline,
                newPassages,facts,previous.gaps,unknown,previous.aliases,List.copyOf(prompts),previous.pages,
                previous.observations,previous.instruction,trace);
    }
    private void loadPages(RewriteStudy s,long first,List<Page> pages,List<Observation> rows) {
        var items=answers.findByQuestionIdOrderByCollectedAtDesc(s.questionId).stream()
                .filter(a->s.brandId.equals(a.brandId)&&!a.demoSeed&&a.succeeded()&&a.id>=first)
                .filter(a->"deepseek-web".equals(a.modeKey)||"qwen-native".equals(a.modeKey))
                .limit(200).sorted(Comparator.comparing(a->a.id)).toList();
        if(items.isEmpty())return;
        var links=citations.findByBrandIdAndResponseIdInAndOrigin(s.brandId,items.stream().map(a->a.id).toList(),"CITED");
        var byId=new HashMap<Long,List<Citation>>();
        for(var c:links)if(web(c.url)&&c.title!=null&&!c.title.isBlank())
            byId.computeIfAbsent(c.responseId,k->new ArrayList<>()).add(c);
        var urlIds=new HashMap<String,Integer>();
        for (var a:items) {
            var keys=new LinkedHashSet<Integer>();
            for(var c:byId.getOrDefault(a.id,List.of()).stream().sorted(Comparator.comparing(c->c.id)).toList()){
                int i=urlIds.computeIfAbsent(c.url,url->{pages.add(new Page(c.title,url));return pages.size()-1;});
                keys.add(i);
            }
            rows.add(new Observation(a.id,a.modeKey,a.collectedAt.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString(),List.copyOf(keys)));
        }
    }
}
