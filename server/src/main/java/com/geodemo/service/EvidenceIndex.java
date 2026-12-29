package com.geodemo.service;

import java.util.*;
import java.util.stream.IntStream;
import static com.geodemo.service.AgentSignals.*;
import static com.geodemo.service.LocalIndex.*;
import static com.geodemo.service.OptimizationTools.*;
import static com.geodemo.service.StrategyBuilder.*;

/** Build child search keys and bounded parent contexts only from the frozen, validated source. */
final class EvidenceIndex {
    private EvidenceIndex(){}
    static final String SINGLE="原分段", LINKED="同源联读", FACETS="多属性联读";
    static final String RECOVERED="回查原文", EXTENDED="回查并扩展索引";
    static boolean recovered(String layout){return RECOVERED.equals(layout)||EXTENDED.equals(layout);}
    private record Origin(String url,String hash){}
    private static final int MAX_CHARS=380, MAX_FACTS=6;

    // A short retrieval unit can locate a fact without truncating its neighbours. Never transfer
    // context across a different source URL, a different snapshot or an unreviewed product page.
    static Draft connect(Plan plan,Analysis analysis,Draft draft,String category,boolean facets) {
        return connect(plan,analysis,draft,category,facets,List.of());
    }
    static Draft connect(Plan plan,Analysis analysis,Draft draft,String category,boolean facets,List<Fact> extra) {
        var groups=new LinkedHashMap<Origin,List<Fact>>();
        for(var m:analysis.evidence()){
            var f=m.fact();
            if(!m.official() || !draft.facts().contains(f) || !plan.facts().contains(f)
                    || f.sha256()==null || !f.sha256().matches("[a-fA-F0-9]{64}") || f.url()==null)continue;
            groups.computeIfAbsent(new Origin(f.url(),f.sha256()),k->new ArrayList<>()).add(f);
        }
        var pages=new ArrayList<>(draft.passages());
        var added=new LinkedHashMap<String,Passage>();
        var used=new LinkedHashSet<Fact>();
        for(var entry:groups.entrySet()){
            var facts=entry.getValue().stream().distinct()
                    .sorted(Comparator.comparingInt(plan.facts()::indexOf)).toList();
            if(facts.size()<2 || facts.size()>MAX_FACTS || facts.stream().filter(f->!price(f)).count()<2)continue;
            String title=(category.isBlank()?"":category+" · ")+StrategyPolicy.label(plan);
            var first=facts.getFirst();
            String body=first.publisher()+" · "+first.date()+"\n"+
                    String.join("\n",facts.stream().map(Fact::excerpt).distinct().toList());
            // Don't clip a qualifier or safety note just to fit an index budget.
            if(body.length()>MAX_CHARS)continue;
            var supplements=new ArrayList<Fact>();
            for(var f:extra){
                if(!SourceRecovery.same(first,f) || body.contains(f.excerpt()) || body.length()+1+f.excerpt().length()>MAX_CHARS)continue;
                supplements.add(f);
                body+="\n"+f.excerpt();
            }
            if(!extra.isEmpty() && supplements.isEmpty())continue;
            var children=new ArrayList<Passage>();
            for(var child:pages){
                if(!child.key().equals(plan.target()) || !"LOCAL".equals(child.kind())
                        || !entry.getKey().url().equals(child.url()))continue;
                if(plan.candidate().stream().anyMatch(x->x.text().equals(child.text()) && x.url().equals(child.url()))){
                    if(!supplements.isEmpty() && facts.containsAll(plan.facts()))children.add(child);
                    continue;
                }
                var visible=draft.facts().stream().filter(f->child.text().contains(f.excerpt())).toList();
                if(visible.isEmpty() || !facts.containsAll(visible) || visible.stream().allMatch(OptimizationTools::price))continue;
                children.add(child);
            }
            if(children.size()<2)continue;
            used.addAll(supplements);
            for(var child:children)add(added,child.embedding(),plan.target(),title,first.url(),body);
            pages.removeAll(children);
            if(facets && !supplements.isEmpty()){
                for(var f:supplements)add(added,title+" · "+String.join("、",f.terms())+"\n"+f.excerpt(),
                        plan.target(),title,first.url(),body);
            }else if(facets){
                // Complement a single-attribute key with a compact index of related product attributes.
                // No question, rival text, generated answer or feedback quote is copied into the keys.
                var features=facts.stream().filter(f->!price(f)).toList();
                for(var fact:features){
                    var terms=new LinkedHashSet<>(fact.terms());
                    terms.addAll(expansions(fact));
                    String key=title+" · "+String.join("、",terms)+"\n"+fact.excerpt();
                    add(added,key,plan.target(),title,first.url(),body);
                }
                var related=features.stream().filter(f->!expansions(f).isEmpty()).limit(3).toList();
                if(related.size()>1){
                    String key=title+" · "+String.join("、",related.stream().flatMap(f->expansions(f).stream()).distinct().limit(8).toList())
                            +"\n"+String.join("\n",related.stream().map(Fact::excerpt).toList());
                    add(added,key,plan.target(),title,first.url(),body);
                }
            }
        }
        if(added.isEmpty())return draft;
        pages.addAll(0,added.values());
        String note=facets?"用单项和多项属性分别检索。":"用短片段检索。";
        if(!used.isEmpty())note="回查官网，补入 "+used.size()+" 条同版本原文。"+(facets?"新增原文也可单独检索。":"保留原有检索入口。");
        var visible=new ArrayList<>(draft.facts());
        visible.addAll(used);
        return new Draft(draft.tool(),draft.title(),note+"命中后可读同一官网页面、同一快照的关联原文。每个来源仍只占一个名额，检索词不发给回答模型。",
                List.copyOf(visible),List.copyOf(pages));
    }
    private static void add(Map<String,Passage> index,String key,String target,String title,String url,String body){
        index.putIfAbsent(key,new Passage(target,title,url,"LOCAL",body,key));
    }

    // Rank the two closest excerpts for each OLD probe independently of the candidate's text.
    // This is a training proxy for evidence availability, never an assertion that a fact proves a claim.
    static List<List<Fact>> expected(LocalIndex index,List<String> probes,List<Fact> facts) {
        var texts=new ArrayList<String>();
        probes.stream().map(StrategyEvaluator::q).forEach(texts::add);
        facts.forEach(f->texts.add(f.title()+"\n"+f.excerpt()));
        var vectors=index.encode(texts);
        return IntStream.range(0,probes.size()).mapToObj(i->
                IntStream.range(0,facts.size()).boxed()
                        .sorted(Comparator.comparingDouble((Integer j)->cosine(vectors[i],vectors[probes.size()+j])).reversed())
                        .limit(2).map(facts::get).toList()).toList();
    }
    static double overlap(List<Fact> visible,List<Fact> expected){
        return expected.isEmpty()?0:(double)expected.stream().filter(visible::contains).count()/expected.size();
    }
}
