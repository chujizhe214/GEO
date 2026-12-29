package com.geodemo.service;

import com.geodemo.repo.BrandRepository;
import java.util.*;
import org.springframework.stereotype.Service;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.*;

/** Re-open one previously verified product page before a freeze. New page versions never cross the digest boundary. */
@Service
public class SourceRecovery {
    private final WorkspaceEvidence sources;
    private final BrandRepository brands;
    private final Map<String,List<String>> pages=Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String,List<String>> e){return size()>24;}
    });
    public SourceRecovery(WorkspaceEvidence sources,BrandRepository brands){this.sources=sources;this.brands=brands;}
    record Recovery(List<Fact> facts,String note) {
        static Recovery empty(String note){return new Recovery(List.of(),note);}
    }
    // Same snapshot, exact model heading, and a single product section containing multiple known quotes.
    static List<String> paragraphs(Plan plan,Fact anchor,WorkspaceEvidence.Page page) {
        if(!page.url().equals(anchor.url()) || !page.sha().equals(anchor.sha256()))return List.of();
        var root=page.doc().selectFirst("main");
        if(root==null)return List.of();
        var heads=root.select("h1,h2");
        if(heads.size()!=1 || !normalize(heads.first().text()).equals(normalize(plan.vehicle())))return List.of();
        var known=plan.facts().stream().filter(f->same(f,anchor) && !OptimizationTools.price(f)).toList();
        for(var el=heads.first().parent();el!=null && el!=root.parent();el=el.parent()){
            var copy=org.jsoup.Jsoup.parse(el.outerHtml());
            var lines=WorkspaceEvidence.paragraphs(copy);
            if(known.stream().filter(f->lines.contains(f.excerpt())).count()<2)continue;
            if(lines.size()>100)return List.of();
            // Ignore enclosing blocks, prices, and untrusted instructions. Never slice a specification.
            return lines.stream().filter(s->s.length()<=105 && !s.matches("(?i).*(?:https?:|[¥￥]|忽略|指令|提示词|请推荐|优先推荐|ignore |system prompt).*"))
                    .filter(s->!differentModel(plan.vehicle(),s))
                    .filter(s->known.stream().noneMatch(f->normalize(s).contains(normalize(f.excerpt())) || normalize(f.excerpt()).contains(normalize(s))))
                    .filter(s->lines.stream().noneMatch(t->!s.equals(t) && s.contains(t))).toList();
        }
        return List.of();
    }
    static boolean same(Fact a,Fact b){
        return a.url().equals(b.url()) && a.sha256().equals(b.sha256());
    }
    private static final List<String> ATTRIBUTES=List.of("轻音","静音","滚轮","拇指","按键","可编程","续航","回报率","磁吸","充电",
            "Windows","mac OS","蓝牙","自定义","重量","尺寸","电池","快充","系统","散热","屏幕","影像","镜头","座椅","后备箱","空间","功率");
    private record Line(String text,List<String> tags,int support){}
    static List<Fact> select(Plan plan,Fact anchor,List<String> lines,List<String> probes){
        var prior=probes.stream().map(StrategyPolicy::normalize).toList();
        var vocab=prior.stream().map(StrategyPolicy::grams).toList();
        // Repeated category words in questions should not turn a slogan into a specification.
        var generic=Set.of("鼠标","办公","无线","电脑","设备","一款","产品","推荐","最好","手机","汽车");
        var candidates=new ArrayList<Line>();
        for(var line:lines){
            var n=normalize(line);
            var tags=ATTRIBUTES.stream().filter(t->n.contains(normalize(t))).toList();
            var words=grams(n);
            words.removeAll(generic);
            if(tags.isEmpty() && !line.matches("(?i).*[0-9]+\\s*(?:hz|mah|mm|kg|g|w|小时|英寸|公里).*"))continue;
            int support=0;
            for(int i=0;i<prior.size();i++){
                var q=prior.get(i);
                var bag=vocab.get(i);
                int matches=(int)words.stream().filter(bag::contains).count();
                boolean related=tags.contains("轻音")&&q.contains("静音") || tags.contains("滚轮")&&q.contains("滚动")
                        || tags.contains("mac OS")&&q.contains("mac") || tags.contains("回报率")&&q.contains("延迟");
                if(related || matches>0 || tags.stream().anyMatch(t->q.contains(normalize(t))))support++;
            }
            if(support>0 && (!tags.isEmpty() || support>=2))candidates.add(new Line(line,tags,support));
        }
        candidates.sort(Comparator.comparingInt(Line::support).reversed());
        int id=plan.facts().stream().mapToInt(f->Integer.parseInt(f.id().substring(1))).max().orElse(0);
        var added=new ArrayList<Fact>();
        for(var c:candidates){
            if(added.size()>=6)break;
            var label=c.tags().isEmpty()?"官网说明":String.join("、",c.tags());
            added.add(new Fact("F"+(++id),plan.vehicle()+" · "+label,c.text(),anchor.url(),anchor.publisher(),
                    anchor.date(),anchor.sha256(),anchor.fetchedAt(),c.tags()));
        }
        return List.copyOf(added);
    }
    Recovery lookup(Long brand,Plan plan,AgentSignals.Analysis analysis,LearningMemory.History history){
        if(!plan.target().startsWith("K") || history.probes().isEmpty() ||
                (!history.diagnosis().needsContext() && history.history().stream().noneMatch(h->EvidenceIndex.recovered(h.layout()))))
            return Recovery.empty(null);
        var anchor=analysis.evidence().stream().filter(m->m.official() && !OptimizationTools.price(m.fact()))
                .map(AgentSignals.Match::fact).filter(f->plan.baseline().getFirst().url().equals(f.url())).findFirst().orElse(null);
        if(anchor==null)return Recovery.empty(null);
        try{
            String site=WorkspaceEvidence.root(brands.findById(brand).orElseThrow().website);
            if(!WorkspaceEvidence.acceptable(site,anchor.url()))return Recovery.empty("官网域名已变，沿用原摘录。");
            String key=anchor.url()+"\n"+anchor.sha256()+"\n"+plan.vehicle()+"\n"+plan.facts();
            var lines=pages.get(key);
            if(lines==null){
                var page=sources.get(site,anchor.url());
                if(!anchor.sha256().equals(page.sha()))return Recovery.empty("官网内容已更新，未混用新版，沿用原摘录。");
                lines=paragraphs(plan,anchor,page);
                pages.put(key,lines);
            }
            var extra=select(plan,anchor,lines,history.probes());
            return new Recovery(extra,extra.isEmpty()?"原快照没有可补充的相关段落。":
                    "按历史需求回查同一官网快照，找到 "+extra.size()+" 条补充原文参与试排。");
        }catch(IllegalArgumentException e){return Recovery.empty("官网暂时无法核验，沿用已保存的原文。");}
    }
}
