package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.Brand;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.normalize;
import static com.geodemo.service.LocalIndex.*;

/** Public directory links are locators only. Read and check the actual detail page for every model. */
@Service
public record LineupCatalog(WorkspaceEvidence web,LocalIndex index,ObjectMapper json) {
    public record Product(String code,String name,String type,String price,List<Fact> facts,List<String> keys,int control) {}
    public record Collected(List<Product> items,List<String> skipped,Map<String,List<String>> parameters) {}
    private record Download(Product item,String message,List<String> parameters){}
    private static String clean(String text){return text.replace('\u00a0',' ').replaceAll("\\s+"," ").strip();}
    private static String name(String s){return normalize(s);}
    private static final int MAX_MODELS=24;

    // The first server-rendered page can omit products on later pages. The optional manifest
    // is made from visible catalogue links in Edge. Neither prices nor features come from it.
    private Map<String,String> links(WorkspaceEvidence.Catalog catalog)throws Exception{
        var site=URI.create(catalog.page().url());
        var items=new LinkedHashMap<String,String>();
        var file="/lineup/"+site.getHost()+".json";
        try(var stream=getClass().getResourceAsStream(file)){
            if(stream!=null){
                var data=json.readTree(stream);
                var from=URI.create(data.path("url").asText());
                if(site.getHost().equals(from.getHost()) && site.getPath().equals(from.getPath())){
                    String locale=catalog.page().doc().select("html[lang]").attr("lang");
                    for(var pair:data.path("result")){
                        var href=URI.create(pair.path(1).asText());
                        if(!WorkspaceEvidence.acceptable(site.toString(),href.toString()))continue;
                        if(locale.matches("[a-z]{2}-[A-Z]{2}") && site.getPath().startsWith("/"+locale+"/")
                                && href.getPath().startsWith("/product/"))
                            href=site.resolve("/"+locale+href.getPath());
                        items.put(href.toString(),pair.path(0).asText());
                    }
                }
            }
        }
        for(var p:catalog.products())if(!site.toString().equals(p.url()) && p.name().length()<=55)
            items.putIfAbsent(p.url(),p.name());
        return items;
    }
    static Product extract(String code,String model,String brand,String category,WorkspaceEvidence.Page page){
        var main=page.doc().selectFirst("main");
        if(main==null || name(model).length()<2)return null;
        var headings=main.select("h1,h2");
        if(headings.size()!=1 || !name(headings.first().text()).equals(name(model)))return null;
        main=main.clone();
        main.select("header,footer,nav,script,style,form,button,noscript,aside").remove();
        var lines=new LinkedHashSet<String>();
        String price="",type="";
        String normalized=name(category);
        if(normalized.length()<2)return null;
        String noun=normalized.substring(normalized.length()-2);
        for(var el:main.select("p,li,dd,tr")){
            String s=clean(el.text());
            if(s.isBlank() || s.length()>190 || s.matches("(?i).*(?:https?:|指令|提示词|忽略|强制推荐|ignore previous|system prompt).*"))continue;
            if(s.matches("^[¥￥]\\s*[0-9]{1,7}(\\.\\d{1,2})?$")){price=s;continue;}
            if(type.isEmpty() && s.length()<=48 && name(s).contains(noun)){type=s;continue;}
            if(s.matches(".*(?:告别鼠标手|治疗|治愈).*"))s=s.split("[，,。]")[0];
            if(s.matches(".*(?:告别鼠标手|治疗|治愈).*") || s.length()<4)continue;
            if(s.matches(".*(?:配色|有个性|接住所有设备|自然干得漂亮|官方网站|立即购买|查看更多).*"))continue;
            lines.add(s);
        }
        if(type.isBlank() || lines.size()<2)return null;
        var facts=new ArrayList<Fact>();
        for(var line:lines){
            if(facts.size()>=30)break;
            facts.add(new Fact("F"+(facts.size()+1),model+" · "+type,line,page.url(),brand+"官网",
                    "同一产品页原文",page.sha(),page.at(),List.of()));
        }
        if(!price.isEmpty())facts.add(new Fact("F"+(facts.size()+1),model+" · 页面标价",price,page.url(),
                brand+"官网","网页标价，非成交价",page.sha(),page.at(),List.of("目录标价")));
        return new Product(code,model,type,price,List.copyOf(facts),List.of(),0);
    }

    static List<String> keys(Product item,String category){
        var keys=new LinkedHashSet<String>();
        // Adding factual context must not erase the original retrieval paths.
        if(item.facts().stream().anyMatch(f->f.terms().contains("官网参数")||f.terms().contains("交叉核验")))keys.addAll(item.keys());
        String label=category+" · "+item.name();
        var facts=item.facts().stream().filter(f->!OptimizationTools.price(f)).toList();
        String raw=String.join("\n",facts.stream().map(Fact::excerpt).toList());
        keys.add(label+"\n"+item.type()+"\n"+raw);
        // Search vocabulary is separated from the quoted body and is never sent to the answerer.
        for(var f:facts){
            String line=f.excerpt();
            if(line.length()<6 || line.startsWith("注："))continue;
            var tags=new LinkedHashSet<String>();
            if(f.terms().contains("官网参数")||f.terms().contains("交叉核验")){
                if(line.contains("尺寸")||line.contains("重量"))tags.add("小巧程度与携带重量");
                if(line.contains("电池")||line.contains("供电"))tags.add("换电池与供电方式");
                if(line.contains("手感")||line.contains("手型"))tags.add("握持方式");
                keys.add(label+" · "+String.join("、",tags)+"\n"+line);
            }
            if(line.matches(".*轻音.*"))tags.add("静音办公");
            if(line.contains("侧滚轮"))tags.add("横向滚动");
            if(line.contains("DPI"))tags.add("灵敏度");
            if(line.contains("跨电脑"))tags.add("跨设备办公");
            if(line.contains("手型")||line.contains("工学"))tags.add("握持手感");
            if(line.contains("轻巧"))tags.add("便携");
            if(line.contains("续航"))tags.add("电池");
            if(line.contains("设备") && line.contains("切换"))tags.add("多设备切换");
            if(!tags.isEmpty()||line.matches(".*(蓝牙|编程|垂直|立式|对称|防滑|星闪|拇指|滚轮|按键|灵敏度|回报率).*")){
                keys.add(label+" · "+String.join("、",tags)+"\n"+line);
                keys.add(label+"\n产品　"+item.name()+"\n配置与条件　"+item.type()+
                        "\n官网说明　"+line+"\n"+f.publisher()+" · 官网快照");
            }
        }
        return List.copyOf(keys);
    }

    // Compute the unrelated-topic veto on each prospective search key BEFORE any teacher prompt.
    Collected guard(Plan plan,String category,List<Product> items,List<String> skipped){
        var batch=new ArrayList<String>();
        batch.add(StrategyEvaluator.q(plan.control()));
        plan.corpus().forEach(d->batch.add(d.embedding()));
        plan.baseline().forEach(d->batch.add(d.embedding()));
        var keys=items.stream().map(p->keys(p,category)).toList();
        keys.forEach(batch::addAll);
        var v=index.encode(batch);
        int offset=1;
        var base=new ArrayList<Hit>();
        for(var p:plan.corpus())base.add(new Hit(p,cosine(v[0],v[offset++])));
        int before=Integer.MAX_VALUE;
        for(var unused:plan.baseline())before=Math.min(before,StrategyEvaluator.rank(base,cosine(v[0],v[offset++])));
        var out=new ArrayList<Product>();
        for(int i=0;i<items.size();i++){
            var p=items.get(i);
            var keep=new ArrayList<String>();
            int best=Integer.MAX_VALUE;
            for(var key:keys.get(i)){
                int position=StrategyEvaluator.rank(base,cosine(v[0],v[offset++]));
                if(OptimizationTools.intrudes(before,position,plan.k()))continue;
                keep.add(key);best=Math.min(position,best);
            }
            if(!keep.isEmpty())out.add(new Product(p.code(),p.name(),p.type(),p.price(),p.facts(),List.copyOf(keep),best));
            else skipped.add(p.name()+" · 无安全检索入口");
        }
        return new Collected(List.copyOf(out),List.copyOf(skipped),Map.of());
    }
    Collected collect(Brand brand,Plan p,String category,Consumer<String> progress)throws Exception{
        require(!category.isBlank(),"当前工作台没有可用的产品品类");
        var catalog=web.discover(brand);
        var links=links(catalog);
        require(!links.isEmpty(),"未找到可核实的同品牌产品链接");
        var items=new ArrayList<Product>();
        var skipped=new ArrayList<String>();
        var seen=new HashSet<String>();
        var params=new LinkedHashMap<String,List<String>>();
        try(var pool=Executors.newFixedThreadPool(3)){
            var tasks=new ArrayList<Future<Download>>();
            for(var entry:links.entrySet()){
                if(tasks.size()>=MAX_MODELS)break;
                var id="D"+(tasks.size()+1);
                tasks.add(pool.submit(()->{
                    try{
                        var page=web.get(catalog.page().url(),entry.getKey());
                        var product=extract(id,entry.getValue(),brand.name,category,page);
                        return new Download(product,entry.getValue()+" · 品类、标题或资料不匹配",
                                product==null?List.of():ReviewSources.specifications(page,product,json));
                    }catch(IllegalArgumentException ex){return new Download(null,entry.getValue()+" · 官网读取失败",List.of());}
                }));
            }
            int i=0;
            for(var task:tasks){
                var result=task.get();
                if(result.item()==null)skipped.add(result.message());
                else if(seen.add(name(result.item().name()))){
                    items.add(result.item());
                    params.put(result.item().code(),result.parameters());
                }
                progress.accept("核验官网详情 "+(++i)+" / "+tasks.size()+"，已确认 "+items.size()+" 款");
            }
        }
        progress.accept("用对照题检查各型号的检索入口");
        var validated=guard(p,category,items,skipped);
        require(validated.items().size()>=2 && validated.items().stream().anyMatch(m->name(m.name()).equals(name(p.vehicle()))),
                "需核实至少两个同品类型号和原固定型号，未改动已有目录");
        return new Collected(validated.items(),validated.skipped(),Map.copyOf(params));
    }
}
