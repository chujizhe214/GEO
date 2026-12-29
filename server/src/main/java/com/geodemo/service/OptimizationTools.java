package com.geodemo.service;

import java.net.URI;
import java.util.*;
import static com.geodemo.service.AgentSignals.*;
import static com.geodemo.service.OptimizationPlanner.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.LocalIndex.*;
import static com.geodemo.service.StrategyEvaluator.Pair;

public final class OptimizationTools {
    private OptimizationTools(){}
    public record Draft(Tool tool,String title,String explanation,List<Fact> facts,List<Passage> passages) {}
    public record Option(Tool tool,String label,String description,Integer position,Integer control,String blocked) {}

    static Plan variant(Plan p,Draft d) {
        return new Plan(p.vehicle(),p.target(),p.main(),p.control(),p.forumTitle(),p.k(),p.baselineTitle(),d.title(),
                p.version(),p.choices(),p.corpus(),p.baseline(),d.passages(),d.facts(),p.gaps(),p.unknown(),
                p.aliases(),p.prompts(),p.pages(),p.observations(),p.instruction(),p.trace());
    }
    private static String tags(Fact f) {
        return f.terms().isEmpty()?f.title():String.join("、",f.terms());
    }
    static List<String> common(Analysis a,Fact f) {
        return f.terms().stream().filter(t->a.missing().contains(t) &&
                a.rivals().stream().anyMatch(r->r.aspects().contains(t))).toList();
    }
    static int count(Analysis a,Fact f) {
        var host=URI.create(f.url()).getHost().replaceFirst("^www\\.","");
        return a.domains().stream().filter(d->d.host().equals(host)).mapToInt(Domain::count).sum();
    }
    private static String proof(Fact f){
        return f.publisher()+" · "+f.date()+"\n"+f.excerpt();
    }
    static boolean price(Fact f){return f.terms().equals(List.of("目录标价"));}
    // A standalone price must not inherit the feature list of unrelated chunks.
    static List<Passage> scoped(List<Passage> passages,List<Fact> facts,String product){
        var price=facts.stream().filter(OptimizationTools::price).findFirst().orElse(null);
        var result=new ArrayList<Passage>();
        for(var page:passages){
            var visible=facts.stream().filter(f->page.text().contains(f.excerpt())).toList();
            if(visible.isEmpty())continue;
            if(visible.stream().allMatch(OptimizationTools::price)&&facts.stream().anyMatch(f->!price(f)))continue;
            String title=product+" · "+String.join("、",visible.stream().map(OptimizationTools::tags).distinct().toList());
            String body=page.text();
            if(price!=null&&!visible.contains(price))body+="\n目录标价 · "+proof(price);
            result.add(new Passage(page.key(),title,page.url(),page.kind(),body));
        }
        return List.copyOf(result);
    }
    static Draft build(Tool tool,Plan p,Analysis a,Intent intent) {
        var chosen=intent.refs().stream().map(id->a.evidence().stream().filter(m->m.fact().id().equals(id))
                .findFirst().orElseThrow()).toList();
        var eligible=chosen.stream().filter(m->switch(tool){
            case STRUCTURE,SOURCE -> true;
            case SEMANTIC -> !expansions(m.fact()).isEmpty();
            case SITE -> m.official();
            case RIVAL -> !common(a,m.fact()).isEmpty();
        }).toList();
        if(eligible.isEmpty())return new Draft(tool,"",chosen.isEmpty()?"没有足够的相关原文":switch(tool){
            case SEMANTIC -> "所选原文缺少可关联的场景词";
            case SITE -> "所选证据没有可用的官网摘录";
            case RIVAL -> "历史回答中，竞品同句属性与本次原稿缺口没有交集";
            default -> "缺少可追溯资料";
        },List.of(),List.of());
        var facts=eligible.stream().map(Match::fact).toList();
        if(tool==Tool.SOURCE)facts=facts.stream().sorted(Comparator.comparingInt((Fact f)->count(a,f)).reversed()).toList();
        var main=facts.getFirst();
        var topics=String.join("、",facts.stream().flatMap(f->f.terms().stream()).distinct().limit(5).toList());
        var label=StrategyPolicy.label(p)+" · ";
        var title=label+switch(tool){
            case STRUCTURE -> topics+"配置与适用条件";
            case SEMANTIC -> String.join("、",expansions(main).stream().limit(3).toList())+" · "+tags(main);
            case SOURCE -> topics+"的资料出处与时间";
            case SITE -> topics+"常见问题";
            case RIVAL -> String.join("、",common(a,main))+"选购对比项";
        };
        var explanation=switch(tool){
            case STRUCTURE -> "将 "+facts.size()+" 条原文按产品、属性、条件和出处拆成字段。";
            case SEMANTIC -> "给原文添加场景索引词，例如「"+expansions(main).getFirst()+"」关联「"+tags(main)+"」。";
            case SOURCE -> "按历史回答引用该域名的次数排序并标注日期。首条来源见于 "+count(a,main)+" 条回答。";
            case SITE -> "把官网已核实的 "+facts.size()+" 条摘录整理成常见问题草案，仅在本机试排。";
            case RIVAL -> "竞品与「"+common(a,main).getFirst()+"」在历史回答中同句出现，原稿未覆盖。只补入该产品原文。";
        };
        // Headings and labels come only from controlled templates. No question, generated prose or rival claim is indexed.
        var passages=new ArrayList<Passage>();
        var chunk=new StringBuilder();
        for(var m:facts){
            var line=switch(tool){
                case STRUCTURE -> "产品　"+StrategyPolicy.label(p)+"\n属性　"+tags(m)+"\n依据　"+proof(m);
                case SEMANTIC -> "检索主题（非产品结论）　"+String.join("、",expansions(m))+"\n"+proof(m);
                case SOURCE -> m.url()+"\n快照时间　"+m.fetchedAt()+"\n"+proof(m);
                case SITE -> "问　"+StrategyPolicy.label(p)+"的"+tags(m)+"有哪些官方说明？\n答　"+proof(m);
                case RIVAL -> "同类产品核对项　"+String.join("、",common(a,m))+"\n"+StrategyPolicy.label(p)+"可核查的资料　"+proof(m);
            };
            if(!chunk.isEmpty()&&chunk.length()+line.length()>390){
                passages.add(new Passage(p.target(),title,p.baseline().getFirst().url(),"LOCAL",chunk.toString()));
                chunk.setLength(0);
            }
            if(!chunk.isEmpty())chunk.append("\n\n");
            chunk.append(line);
        }
        passages.add(new Passage(p.target(),title,p.baseline().getFirst().url(),"LOCAL",chunk.toString()));
        return new Draft(tool,title,explanation,facts,StrategyPolicy.legacyNames(p.vehicle()).isEmpty()
                ? scoped(passages,facts,StrategyPolicy.label(p)) : passages);
    }

    static boolean intrudes(int before, int after, int k) {
        return before>k && after<=k;
    }
    static String guard(Pair pair,int k) {
        if(intrudes(pair.control().before(),pair.control().after(),k))return "挤入无关对照题前 "+k+"，已排除";
        if(pair.before().position()<=k&&pair.after().position()>k)return "目标页从前 "+k+" 跌出，已排除";
        return "";
    }
}
