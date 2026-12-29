package com.geodemo.service;

import java.util.*;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import static com.geodemo.service.AgentSignals.*;
import static com.geodemo.service.LearningMemory.*;
import static com.geodemo.service.LocalIndex.Passage;
import static com.geodemo.service.OptimizationPlanner.*;
import static com.geodemo.service.OptimizationTools.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyEvaluator.Pair;

/** Compare single tools and compositions under one target key. The next blind prompt is not an input. */
@Service
public record StrategyMixer(StrategyEvaluator evaluator) {
    public record Candidate(List<Tool> tools,double score,double feedback,double retrieval,double coverage,
                            int control,String blocked,String layout,int hits,Double evidenceFit) {}
    public record Policy(List<Tool> tools,int samples,List<Feedback> history,List<Weight> weights,
                         List<Candidate> candidates,String reason,int probes,String layout,Diagnosis diagnosis) {}
    record Choice(Policy policy,List<Option> options,Draft draft,Pair pair) {}
    private record Proposal(List<Tool> tools,Draft draft,String layout) {}
    private record Ranked(Candidate candidate,Draft draft,Pair pair) {}

    static String names(List<Tool> tools) {return String.join(" + ",tools.stream().map(t->t.label).toList());}
    static List<List<Tool>> combinations(List<Tool> available){
        var result=new ArrayList<List<Tool>>();
        for(int mask=1;mask<(1<<available.size());mask++){
            if(Integer.bitCount(mask)>3)continue;
            var group=new ArrayList<Tool>();
            for(int i=0;i<available.size();i++)if((mask&(1<<i))!=0)group.add(available.get(i));
            result.add(List.copyOf(group));
        }
        return result;
    }
    static boolean applies(Tool tool,Match m,Analysis a){
        return switch(tool){
            case STRUCTURE,SOURCE -> true;
            case SEMANTIC -> !expansions(m.fact()).isEmpty();
            case SITE -> m.official();
            case RIVAL -> !common(a,m.fact()).isEmpty();
        };
    }
    // Each searchable section keeps an entire source excerpt. The winning section alone can enter Top K.
    // Never index a probe, an evaluator answer or a competitor assertion.
    static Draft compose(Plan p,Analysis a,List<Match> selected,List<Tool> tools){
        var facts=new ArrayList<Fact>();
        var passages=new ArrayList<Passage>();
        String vehicle=StrategyPolicy.label(p);
        var notes=new ArrayList<String>();
        for(var tool:tools)notes.add(switch(tool){
            case STRUCTURE -> "按产品和属性分栏";
            case SEMANTIC -> "添加同义场景检索词";
            case SOURCE -> "标明原始网址和抓取日期";
            case SITE -> "把官网说明转成常见问答";
            case RIVAL -> "标出竞品共现而原稿缺失的维度";
        });
        for(var m:selected){
            var active=tools.stream().filter(t->applies(t,m,a)).toList();
            if(active.isEmpty())continue;
            var f=m.fact();
            String tags=f.terms().isEmpty()?f.title():String.join("、",f.terms());
            String heading=vehicle+" · "+tags;
            var body=new StringBuilder();
            if(active.contains(Tool.STRUCTURE))
                body.append("产品　").append(vehicle).append("\n配置与条件　").append(tags).append('\n');
            if(active.contains(Tool.SEMANTIC)){
                var phrases=expansions(f);
                heading+=" · "+String.join("、",phrases.stream().limit(3).toList());
                body.append("关联检索词（仅供检索）　").append(String.join("、",phrases)).append('\n');
            }
            if(active.contains(Tool.RIVAL))
                body.append("同类产品比较维度　").append(String.join("、",common(a,f))).append('\n');
            if(active.contains(Tool.SITE))
                body.append("问　").append(vehicle).append("的").append(tags).append("有哪些官方说明？\n答　");
            body.append(f.excerpt()).append('\n').append(f.publisher()).append(" · ").append(f.date());
            if(active.contains(Tool.SOURCE))
                body.append('\n').append(f.url()).append(" · 抓取于 ").append(f.fetchedAt().toString(),0,10);
            facts.add(f);
            passages.add(new Passage(p.target(),heading,p.baseline().getFirst().url(),"LOCAL",body.toString()));
        }
        if(facts.stream().anyMatch(OptimizationTools::price) && facts.size()>1){
            var price=facts.stream().filter(OptimizationTools::price).findFirst().orElseThrow();
            passages.removeIf(item->item.text().contains(price.excerpt()));
            passages.replaceAll(item->new Passage(item.key(),item.title(),item.url(),item.kind(),
                    item.text()+"\n目录标价 · "+price.excerpt()+" · "+price.publisher()+" · "+price.date()));
        }
        // The reviewed rewrite is a competing passage, never an extra retrieval slot.
        if(p.target().startsWith("K")&&tools.contains(Tool.SITE)&&facts.containsAll(p.facts()))
            p.candidate().stream().filter(d->"LOCAL".equals(d.kind())).forEach(passages::add);
        return new Draft(tools.getFirst(),vehicle+" · "+names(tools),String.join("，",notes)+"。按证据分段，仅最匹配的一段参与回答。",
                List.copyOf(facts),List.copyOf(passages));
    }

    // Keep the old page searchable after repeated losses. A retained hit is never an improvement by itself.
    static Draft augment(Plan plan,Draft d){
        String prefix=ResearchTools.clip(plan.baselineTitle(),32)+" · ";
        var passages=new ArrayList<>(plan.baseline());
        for(var p:d.passages())passages.add(new Passage(p.key(),prefix+p.title(),p.url(),p.kind(),p.text(),
                p.indexText()==null?null:prefix+p.indexText()));
        return new Draft(d.tool(),d.title(),d.explanation()+" 保留原稿作后备，新增证据沿用原稿类别。",d.facts(),List.copyOf(passages));
    }

    static double feedback(List<Tool> group,List<Weight> weights,List<Feedback> history){
        var exact=history.stream().filter(h->h.tools().size()==group.size()&&h.tools().containsAll(group)).toList();
        double individual=weights.stream().filter(w->group.contains(w.tool())).mapToDouble(Weight::weight).average().orElse(0.5);
        return 0.6*individual+0.4*estimate(exact);
    }
    static double signal(Pair pair,int k) {
        if(pair.reused())return 0;
        int rank=pair.after().position();
        // A higher retrieval rank alone cannot substitute for a favorable blind answer.
        return rank<=k?0.65+0.35/rank:0;
    }
    static double layoutCredit(double tools,List<Feedback> history,String layout){
        return .75*tools+.25*estimate(history.stream().filter(h->layout.equals(h.layout())).toList());
    }
    private static double evidenceFit(Plan p,Draft d,List<Pair> pairs,List<List<Fact>> expected) {
        double sum=0;
        for(int i=0;i<pairs.size();i++){
            var pair=pairs.get(i);
            if(pair.reused() || pair.after().position()>p.k())continue;
            var facts=AutonomousExperiment.visibleFacts(p,d,pair.after().hits());
            sum+=EvidenceIndex.overlap(facts,expected.get(i));
        }
        return sum/pairs.size();
    }
    static double coverage(List<Match> facts,Analysis a,List<Tool> group){
        // Breadth of source coverage and complementary transformations, normalized to the available facts.
        double units=0;
        for(var fact:facts){
            long n=group.stream().filter(tool->applies(tool,fact,a)).count();
            if(n>0)units+=0.7+0.1*n;
        }
        return facts.isEmpty()?0:Math.min(1,units/facts.size());
    }
    static double score(double feedback,double retrieval,double coverage,double priority) {
        return .40*feedback+.40*retrieval+.15*coverage+.05*priority;
    }

    // Repeated inconclusive blind trials allow an alternative index title. No new claim, document
    // slot or query text is added. The original alternatives still compete in the same retrieval test.
    static Draft categorize(Draft d,String category) {
        if(category.isBlank())return d;
        var chunks=d.passages().stream().map(x->new Passage(x.key(),category+" · "+x.title(),
                x.url(),x.kind(),x.text())).toList();
        return new Draft(d.tool(),d.title(),d.explanation()+" 为检索标题补上工作台品类「"+category+"」。",d.facts(),chunks);
    }

    Choice select(Plan p,Analysis a,History memory,Intent intent,String exploration,String category,Function<Draft,Long> rejectedBy) {
        return select(p,a,memory,intent,exploration,category,rejectedBy,SourceRecovery.Recovery.empty(null));
    }
    Choice select(Plan p,Analysis a,History memory,Intent intent,String exploration,String category,Function<Draft,Long> rejectedBy,
                  SourceRecovery.Recovery extra) {
        boolean freeze=exploration==null;
        var available=a.evidence().stream().filter(m->freeze||intent.refs().contains(m.fact().id()))
                .sorted(Comparator.comparingInt(m->freeze?Integer.parseInt(m.fact().id().substring(1)):intent.refs().indexOf(m.fact().id()))).toList();
        var tools=Arrays.stream(Tool.values()).filter(t->available.stream().anyMatch(m->applies(t,m,a))).toList();
        var proposals=new ArrayList<Proposal>();
        boolean retain=memory.dropouts()>=2;
        boolean tryLinked=freeze && (!extra.facts().isEmpty() || memory.diagnosis().needsContext() || memory.history().stream()
                .anyMatch(h->!EvidenceIndex.SINGLE.equals(h.layout()) && "ACCEPT".equals(h.action())));
        boolean tryCategory=freeze && !category.isBlank() && tools.contains(Tool.SEMANTIC) &&
                memory.history().stream().filter(h->"KEEP".equals(h.action())).count()>=2;
        for(var group:combinations(tools)){
            Draft draft=!freeze&&group.size()==1 ? build(group.getFirst(),p,a,intent) : compose(p,a,available,group);
            if(tryCategory && group.contains(Tool.SEMANTIC))draft=categorize(draft,category);
            proposals.add(new Proposal(group,retain?augment(p,draft):draft,EvidenceIndex.SINGLE));
            if(tryLinked){
                for(boolean facets:List.of(false,true)){
                    if(facets && !group.contains(Tool.SEMANTIC))continue;
                    var linked=EvidenceIndex.connect(p,a,draft,category,facets);
                    if(linked==draft)continue;
                    proposals.add(new Proposal(group,retain?augment(p,linked):linked,
                            facets?EvidenceIndex.FACETS:EvidenceIndex.LINKED));
                    if(!extra.facts().isEmpty() && group.contains(Tool.SITE)){
                        var recovered=EvidenceIndex.connect(p,a,draft,category,facets,extra.facts());
                        if(recovered!=draft)proposals.add(new Proposal(group,retain?augment(p,recovered):recovered,
                                facets?EvidenceIndex.EXTENDED:EvidenceIndex.RECOVERED));
                    }
                }
            }
        }
        var probes=new ArrayList<String>();
        if(!freeze)probes.add(exploration);
        probes.addAll(memory.probes());
        if(probes.isEmpty())probes.add(p.main());
        boolean compareLayouts=proposals.stream().anyMatch(d->!EvidenceIndex.SINGLE.equals(d.layout()));
        var referenceFacts=new ArrayList<>(available.stream().map(Match::fact).toList());
        referenceFacts.addAll(extra.facts());
        var expected=compareLayouts?EvidenceIndex.expected(evaluator.lab().index(),probes,referenceFacts):List.<List<Fact>>of();
        var series=evaluator.replay(proposals.stream().map(d->variant(p,d.draft())).toList(),probes);
        var weights=weights(memory.history());
        var scored=new ArrayList<Ranked>();
        var singles=new EnumMap<Tool,Option>(Tool.class);
        for(int i=0;i<proposals.size();i++){
            var d=proposals.get(i);
            var pairs=series.get(i);
            var first=pairs.getFirst();
            var group=d.tools();
            var prior=rejectedBy.apply(d.draft());
            String blocked="";
            if(prior!=null)blocked="相同草案在实验 #"+prior+" 被撤回";
            else if(intrudes(first.control().before(),first.control().after(),p.k()))blocked="挤入无关对照题前 "+p.k();
            else if(!freeze)blocked=guard(first,p.k());
            if(group.size()==1)singles.put(group.getFirst(),new Option(group.getFirst(),group.getFirst().label,
                    d.draft().explanation(),first.after().position(),first.control().after(),blocked));
            double historyFit=pairs.stream().skip(freeze?0:1).mapToDouble(pair->signal(pair,p.k())).average().orElse(signal(first,p.k()));
            double retrieval=freeze?historyFit:0.75*signal(first,p.k())+0.25*historyFit;
            double credit=feedback(group,weights,memory.history());
            Double evidence=null;
            if(compareLayouts){
                evidence=evidenceFit(p,d.draft(),pairs,expected);
                retrieval=.75*retrieval+.25*evidence;
                credit=layoutCredit(credit,memory.history(),d.layout());
            }
            double coverage=coverage(available,a,group);
            double preference=freeze?0:group.stream().filter(intent.priority()::contains)
                    .mapToDouble(t->1d/(1+intent.priority().indexOf(t))).max().orElse(0);
            if(freeze){
                long uses=memory.history().stream().filter(h->group.size()==h.tools().size()&&h.tools().containsAll(group)
                        && (!compareLayouts || d.layout().equals(h.layout()))).count();
                preference=1/Math.sqrt(1+uses);
            }
            double score=score(credit,retrieval,coverage,preference);
            int hits=(int)pairs.stream().filter(x->x.after().position()<=p.k()).count();
            var candidate=new Candidate(group,score,credit,retrieval,coverage,first.control().after(),blocked,d.layout(),hits,evidence);
            scored.add(new Ranked(candidate,d.draft(),first));
        }
        scored.sort(Comparator.comparing((Ranked x)->!x.candidate.blocked().isEmpty())
                .thenComparing(x->!freeze&&x.pair.after().position()>p.k())
                .thenComparing(Comparator.comparingDouble((Ranked x)->x.candidate.score()).reversed()));
        var options=freeze?null:Arrays.stream(Tool.values()).map(t->singles.containsKey(t)?singles.get(t):
                new Option(t,t.label,build(t,p,a,intent).explanation(),null,null,"证据不足")).toList();
        var winner=scored.stream().filter(x->x.candidate.blocked().isEmpty()).findFirst().orElse(null);
        var chosen=winner==null?List.<Tool>of():winner.candidate.tools();
        String why;
        if(winner==null)why=available.isEmpty()&&intent!=null?intent.reason():"候选均被撤回或未通过对照检查，保留原稿。";
        else{
            why="比较 "+scored.size()+" 种方案，选用「"+names(chosen)+"」。";
            if(!freeze)why+="本题检索从第 "+winner.pair.before().position()+" 到第 "+winner.pair.after().position()+" 名。";
            else why+="基于 "+memory.history().size()+" 条过往盲测反馈和 "+probes.size()+" 道历史题试排，未读取本轮新题。";
            long vetoed=scored.stream().filter(x->!x.candidate.blocked().isEmpty()).count();
            if(vetoed>0)why+="已排除 "+vetoed+" 组不合格方案。";
            if(extra.note()!=null)why+=extra.note();
            if(compareLayouts)why+="采用「"+winner.candidate.layout()+"」，历史试排入围 "+winner.candidate.hits()+" / "+probes.size()+" 题。";
            else if(tryCategory)why+="历史盲测至少两次未见增益，本轮语义覆盖方案加入品类「"+category+"」试排。";
            if(retain)why+="历史上有 "+memory.dropouts()+" 次跌出前 "+p.k()+"，改为增补。原稿仍参与检索，同一页面只取一段，复用原稿不加分。";
        }
        var policy=new Policy(chosen,memory.history().size(),memory.history(),weights,scored.stream().map(Ranked::candidate).toList(),
                why,probes.size(),winner==null?null:winner.candidate.layout(),compareLayouts?memory.diagnosis():null);
        return new Choice(policy,options,winner==null?null:winner.draft(),winner==null||freeze?null:winner.pair());
    }
}
