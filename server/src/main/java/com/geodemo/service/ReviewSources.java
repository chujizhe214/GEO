package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import static com.geodemo.service.LineupCatalog.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.*;
import static com.geodemo.service.WorkspaceEvidence.Page;

/** URL discovery is separate from evidence. A search snippet or an LLM answer never becomes a quote. */
@Service
public record ReviewSources(WorkspaceEvidence web,ObjectMapper json,LineupCatalog catalog) {
    public record Article(String code,String title,String kind,String publisher,String url,String sha256,
                          java.time.Instant at,List<String> lines){}
    public record Library(List<Product> official,List<Article> articles,List<String> skipped,String policy,String rules){}
    record Site(String publisher,String path,String selector,String kind){}
    private static final Map<String,Site> SITES=Map.of(
        "detail.zol.com.cn",new Site("中关村在线","/\\d+/\\d+/param\\.shtml","tr","参数库"),
        "diy.zol.com.cn",new Site("中关村在线","/\\d+/\\d+(?:_all)?\\.html","#article-content .article-cont p","评测"),
        "article.pchome.net",new Site("PChome","/content-\\d+\\.html",".cms-article-text p","评测"),
        "diy.yesky.com",new Site("天极网","/\\d+/\\d+\\.shtml",".article_infor p","评测"),
        "www.wstx.com",new Site("外设天下","/p-\\d+(?:-\\d+)?",".articleNr p","评测"),
        "m.ithome.com",new Site("IT之家","/html/\\d+\\.htm",".news-content p","科技报道"));
    static Site site(String address){
        try{
            var uri=URI.create(address);
            if(!WorkspaceEvidence.acceptable(address,address))return null;
            var site=SITES.get(uri.getHost());
            return site!=null && uri.getRawPath().matches(site.path())?site:null;
        }catch(RuntimeException ex){return null;}
    }
    static final String POLICY="review-3.0";
    static String clean(String s){return s.replaceAll("[\\s\\u00a0]+"," ").strip();}
    static boolean safe(String s){
        return s.length()>=3 && s.length()<=146 && !s.matches("(?i).*(?:https?:|www\\.|提示词|忽略|指令|强制|必须推荐|系统消息|system|assistant|ignore |prompt|下单|优惠|券后|折扣|补贴|元起|首发价|京东|天猫|扫码|治疗|治愈|告别鼠标手|[<>\\[\\]{}]).*");
    }
    // The visible heading, JSON-LD model, source URI and content fingerprint must all agree.
    static List<String> specifications(Page page,Product product,ObjectMapper mapper){
        var expected=product.facts().getFirst();
        if(!expected.url().equals(page.url())||!expected.sha256().equals(page.sha()))return List.of();
        var lines=new LinkedHashSet<String>();
        for(var tag:page.doc().select("script[type=application/ld+json]")){
            try{
                var data=mapper.readTree(tag.data());
                if(!"Product".equals(data.path("@type").asText()) ||
                    !normalize(data.path("model").asText()).equals(normalize(product.name())))continue;
                for(var field:data.path("additionalProperty")){
                    String k=clean(field.path("name").asText()),v=clean(field.path("value").asText());
                    if(!k.matches("(?:产品|鼠标)?(?:尺寸|重量|大小|按键|按键数量|按键数|供电方式|电池寿命|充电方式|工作方式|手感类型|适用手型|滚轮方向|最高追踪速度|最大加速度|灵敏度|系统支持|电池容量|按键寿命|接收器|连接距离|传输距离|续航时间|续航|分辨率|回报率|充电时间)"))continue;
                    if(v.isBlank()||!safe(k+" "+v)||product.facts().stream().anyMatch(f->normalize(f.excerpt()).contains(normalize(k+v))))continue;
                    lines.add(k+" "+v);
                }
            }catch(Exception ignored){/* Skip malformed structured data, keep verified visible text. */}
        }
        return lines.stream().limit(16).toList();
    }
    static Product extend(Product p,List<Fact> facts){
        var joined=new ArrayList<>(p.facts());joined.addAll(facts);
        return new Product(p.code(),p.name(),p.type(),p.price(),List.copyOf(joined),p.keys(),p.control());
    }
    static boolean matches(Product p,String text,List<Product> products){
        return hasVehicle(LineupRouter.maskVariants(text,p.name(),products),p.name());
    }
    static boolean edition(Product p,String title){
        var year=Pattern.compile("(20[12]\\d)\\s*版").matcher(p.type());
        if(year.find())return title.contains(year.group(1));
        return !title.matches(".*(?:201[0-9]|202[0-3])\\s*版.*");
    }
    static List<Article> extract(Page page,String brand,List<Product> products){
        Site source=site(page.url());
        if(source==null)return List.of();
        String title=clean(page.doc().title());
        if(!title.contains(brand)||!title.contains("鼠标")||title.length()>165||
           title.matches(".*(?:促销|直降|优惠|厂商|行情|团购|低价|特价|广告|推广|横评|导购|对比推荐).*"))return List.of();
        if(source.kind().equals("评测")&&!title.matches(".*(?:评测|测评|简评|体验|实测|测试).*"))return List.of();
        var subjects=products.stream().filter(p->matches(p,title.replace("MT760&mini","MT760&MT760 mini"),products)&&edition(p,title)).toList();
        if(subjects.isEmpty())return List.of();
        var result=new ArrayList<Article>();
        boolean table=source.kind().equals("参数库");
        var fragments=new LinkedHashSet<String>();
        page.doc().select("script,style,aside,nav,footer,form,noscript,iframe,button").remove();
        for(var el:page.doc().select(source.selector())){
            String line=clean(el.text()).replace("纠错","").strip();
            if(table && (el.select("th").size()!=1 || !line.matches("^(?:按键数|滚轮方向|接收范围|追踪速度|分辨率|人体工学|鼠标尺寸|鼠标重量|供电模式|系统支持|其它性能|连接方式|鼠标大小|鼠标接口|工作方式|最高分辨率|电池寿命|电池容量|按键寿命).*")))continue;
            if(!table && line.matches(".*(?:赞助|转载自|厂商供稿|购买链接|版权声明).*"))continue;
            for(String t:line.split("(?<=[。！？])")){
                String s=t.strip();
                if(!safe(s) || (!table && (s.length()<12||!s.matches("(?i).*(?:手|滚轮|按键|驱动|续航|电池|重量|尺寸|蓝牙|切换|传输|mac|系统|移动|无线|实测|操作|侧键|连接|设备|充电|灵敏度|握持|阻尼|静音|轻音|跨屏|延迟|dpi|鼠标垫|追踪).*"))))continue;
                fragments.add(s);
            }
        }
        for(var p:subjects){
            var lines=new ArrayList<String>();
            for(String s:fragments){
                if(subjects.size()>1&&!matches(p,s,products))continue;
                if(products.stream().anyMatch(other->other!=p&&matches(other,s,products)))continue;
                if(s.matches("(?i).*(?:对比|另一款|相比|不同于|前代|前款|上一代|老款|罗技|雷蛇).*"))continue;
                lines.add(s);
            }
            if(!lines.isEmpty())result.add(new Article(p.code(),title,source.kind(),source.publisher(),page.url(),page.sha(),page.at(),lines.stream().limit(35).toList()));
        }
        return result;
    }
    List<Article> download(String url,String brand,List<Product> products){
        if(site(url)==null)return List.of();
        try{return extract(web.get(url,url),brand,products);}
        catch(RuntimeException e){return List.of();}
    }
    Library prepare(String brand,String category,Plan plan,List<Product> items,Map<String,List<String>> specs,Consumer<String> status)throws Exception{
        var expanded=new ArrayList<Product>();
        for(var p:items){
            var item=p.facts().getFirst();
            var facts=new ArrayList<Fact>();
            for(var text:specs.getOrDefault(p.code(),List.of()))
                facts.add(new Fact("F"+(p.facts().size()+facts.size()+1),item.title(),text,item.url(),item.publisher(),
                    "同页技术参数 · JSON-LD",item.sha256(),item.fetchedAt(),List.of("官网参数")));
            expanded.add(extend(p,facts));
        }
        var skipped=new ArrayList<String>();
        var official=catalog.guard(plan,category,expanded,skipped).items();
        require(official.size()==items.size(),"有型号未通过无关主题测试，请重新核验");
        var articles=new ArrayList<Article>();
        if("雷柏".equals(brand)&&category.contains("鼠标")){
            try(var in=getClass().getResourceAsStream("/lineup/reviews.json");var pool=Executors.newFixedThreadPool(4)){
                var links=json.readValue(in,String[].class);
                var jobs=new LinkedHashMap<String,Future<List<Article>>>();
                for(var u:links)jobs.put(u,pool.submit(()->download(u,brand,items)));
                int n=0;
                for(var e:jobs.entrySet()){
                    var got=e.getValue().get();
                    if(got.isEmpty())skipped.add(e.getKey()+" · 未取得可归属原文");
                    else articles.addAll(got);
                    status.accept("核验评测与参数页 "+(++n)+" / "+links.length);
                }
            }
        }
        return new Library(official,List.copyOf(articles),List.copyOf(skipped),POLICY,ReviewAgent.RULES+"\n"+ReviewAgent.CHECK_PAIRS);
    }
}
