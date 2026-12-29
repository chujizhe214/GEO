package com.geodemo.service;

import com.geodemo.domain.PromptResponse;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.util.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.normalize;

@Service
public record AgentSignals(StrategyBuilder builder) {
    public record Domain(String host,int count,Set<String> modes,Page sample,long answer) {}
    public record Rival(String name,int mentions,List<String> aspects,String quote,Long answer) {}
    public record Match(Fact fact,double similarity,List<String> direct,List<String> related,boolean official) {}
    public record Analysis(String monitored,int observations,int targetMentions,List<Domain> domains,
                           List<Rival> rivals,List<Match> evidence,List<String> missing) {}

    // Retrieval vocabulary, never a source of product claims.
    private static final Map<String,List<String>> RELATED=Map.ofEntries(
        Map.entry("辅助驾驶",List.of("驾驶辅助","智能驾驶","智驾","辅助行车","接管")),
        Map.entry("摄像头",List.of("视觉感知","感知硬件","暗光","摄像装置")),
        Map.entry("激光雷达",List.of("感知硬件","传感器","雷达配置")),
        Map.entry("盲区影像",List.of("侧后方","盲区","变道","转弯","打转向灯")),
        Map.entry("前备箱",List.of("车头储物","前舱","前行李箱","电动开合")),
        Map.entry("储物",List.of("装载","行李","收纳","容积","露营装备","滑雪板","自行车")),
        Map.entry("座椅",List.of("放倒","四六分","后座","折叠")),
        Map.entry("充电桩",List.of("充电站","服务区","补能","充电电压")),
        Map.entry("快充",List.of("快速充电","补电","充电条件")),
        Map.entry("长焦",List.of("远景","远处","拉近拍摄")),
        Map.entry("变焦",List.of("远景","远处")),
        Map.entry("夜景",List.of("夜晚","暗光","低照度")),
        Map.entry("人像",List.of("拍人","人物摄影")),
        Map.entry("稳帧",List.of("帧率稳定","持续性能","掉帧")),
        Map.entry("帧率",List.of("流畅性","游戏性能")),
        Map.entry("散热",List.of("发热","温控")),
        Map.entry("续航",List.of("续航能力","持续时间")),
        Map.entry("设备切换",List.of("多台设备","双电脑办公","切换连接")),
        Map.entry("人体工学",List.of("握持感","手型适配","手掌支撑")),
        Map.entry("定价",List.of("发布价","上市价格","首发价格","指导价"))
    );
    static List<String> expansions(Fact f) {
        var terms=new LinkedHashSet<String>();
        for(var t:f.terms())terms.addAll(RELATED.getOrDefault(t,List.of()));
        if(f.excerpt().contains("跨电脑操作"))terms.add("多台电脑共用");
        if(f.excerpt().contains("文件传输"))terms.add("传文件");
        return List.copyOf(terms);
    }
    // A short workspace category is index metadata, never a specification or a teacher's prompt.
    String category(Long brand,Plan p) {
        var b=builder.lab().brands().findById(brand).orElseThrow();
        return category(b.industry,p.main());
    }
    static String category(String industry,String monitored) {
        var parts=Objects.toString(industry,"").split("[·/|｜>]");
        if(parts.length==0)return "";
        String term=parts[parts.length-1].strip();
        if(!term.matches("[\\p{L}\\p{N} -]{2,20}"))return "";
        var key=normalize(term);
        return key.length()>=2 && normalize(monitored).contains(key.substring(key.length()-2)) ? term : "";
    }
    static boolean valid(String vehicle,Fact fact) {
        return valid(vehicle,fact,null);
    }
    static boolean valid(String vehicle,Fact fact,String site) {
        return (site==null?AuthoritySearch.allowed(fact.url()):WorkspaceEvidence.acceptable(site,fact.url())) && fact.sha256()!=null && fact.sha256().matches("[a-fA-F0-9]{64}")
                && fact.fetchedAt()!=null && !fact.excerpt().isBlank() && !differentModel(vehicle,fact.excerpt());
    }
    static List<Domain> domains(Plan p,List<Observation> rows) {
        var counts=new LinkedHashMap<String,Set<Long>>();
        var modes=new LinkedHashMap<String,Set<String>>();
        var first=new LinkedHashMap<String,Page>();
        for(var r:rows)for(var i:r.refs()){
            if(i<0 || i>=p.pages().size())continue;
            var page=p.pages().get(i);
            if(!web(page.url()))continue;
            var host=URI.create(page.url()).getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.","");
            counts.computeIfAbsent(host,k->new LinkedHashSet<>()).add(r.id());
            modes.computeIfAbsent(host,k->new TreeSet<>()).add(r.mode());
            first.putIfAbsent(host,page);
        }
        return counts.keySet().stream().map(h->new Domain(h,counts.get(h).size(),modes.get(h),first.get(h),
                        counts.get(h).iterator().next()))
                .sorted(Comparator.comparingInt(Domain::count).reversed().thenComparing(Domain::host)).toList();
    }
    static Rival rival(String name,List<String> aliases,List<PromptResponse> samples,List<String> terms) {
        int mentions=0;
        String quote="";
        Long id=null;
        var aspects=new LinkedHashSet<String>();
        for(var sample:samples){
            var text=sample.rawAnswer;
            if(aliases.stream().noneMatch(text::contains))continue;
            mentions++;
            for(String line:text.split("[。！？\\n]")){
                if(aliases.stream().noneMatch(line::contains))continue;
                var co=terms.stream().filter(line::contains).toList();
                if(id==null || (!co.isEmpty() && aspects.isEmpty())){
                    int pos=aliases.stream().mapToInt(line::indexOf).filter(n->n>=0).min().orElse(0);
                    quote=line.substring(Math.max(0,pos-24),Math.min(line.length(),pos+128)).strip();
                    id=sample.id;
                }
                aspects.addAll(co);
            }
        }
        return new Rival(name,mentions,List.copyOf(aspects),quote,id);
    }
    Analysis inspect(Long brand,Plan p,String question){
        var site=builder.lab().brands().findById(brand).orElseThrow().website;
        String origin=StrategyPolicy.legacyNames(p.vehicle()).isEmpty()?WorkspaceEvidence.root(site):null;
        var facts=p.facts().stream().filter(f->valid(p.vehicle(),f,origin)).toList();
        require(!facts.isEmpty(),"本版没有可核对的原文，请先更新循证改写资料");
        var texts=new ArrayList<String>();
        texts.add(StrategyEvaluator.q(question));
        for(var f:facts)texts.add(f.title()+"\n"+f.excerpt());
        var vectors=builder.lab().index().encode(texts);
        var evidence=new ArrayList<Match>();
        var n=normalize(question);
        for(int i=0;i<facts.size();i++){
            var f=facts.get(i);
            var direct=f.terms().stream().filter(t->!t.isBlank()&&n.contains(normalize(t))).toList();
            var related=expansions(f).stream().filter(t->n.contains(normalize(t))).toList();
            evidence.add(new Match(f,LocalIndex.cosine(vectors[0],vectors[i+1]),direct,related,
                    WorkspaceEvidence.acceptable(site,f.url()) || (origin==null && "www.xiaomiev.com".equals(URI.create(f.url()).getHost()))));
        }
        evidence.sort(Comparator.comparingDouble(Match::similarity).reversed());
        var rows=new LinkedHashMap<Long,Observation>();
        for(var row:p.observations())rows.put(row.id(),row);
        var originals=builder.answers().findAllById(rows.keySet()).stream()
                .filter(a->brand.equals(a.brandId)&&!a.demoSeed&&a.succeeded()&&Objects.equals(a.modeKey,rows.get(a.id).mode()))
                .sorted(Comparator.comparing(a->a.id)).toList();
        var terms=facts.stream().flatMap(f->f.terms().stream()).distinct().toList();
        var rivals=builder.lab().brands().findByCompetitorOf(brand).stream()
                .map(b->rival(b.name,CollectionService.aliasesOf(b),originals,terms))
                .sorted(Comparator.comparingInt(Rival::mentions).reversed().thenComparing(Rival::name)).toList();
        String base=p.baseline().stream().map(LocalIndex.Passage::text).reduce("",String::concat);
        var missing=terms.stream().filter(t->!base.contains(t)).toList();
        int hits=(int)originals.stream().filter(a->StrategyPolicy.hasVehicle(a.rawAnswer,p.vehicle(),p.aliases())).count();
        return new Analysis(p.main(),originals.size(),hits,domains(p,originals.stream().map(a->rows.get(a.id)).toList()),
                rivals,evidence,missing);
    }
}
