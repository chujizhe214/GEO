package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.LineupRecord;
import com.geodemo.domain.MonitorQuestion;
import com.geodemo.repo.LineupRepository;
import com.geodemo.repo.QuestionRepository;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

/** Generates only source-backed product attributes. Raw prompts, customer replies and competitor quotes stay local. */
@Service
public record GuideEditor(LineupRepository shelves,QuestionRepository questions,ObjectMapper json) {
    public record Item(String slug,String name,int price,String url,String sourceDate,Map<String,String> traits) {}
    public record Topic(long id,String title,String question,List<String> needs,int from,int to) {}
    public record Catalog(long shelf,String stamp,List<Item> products,List<Topic> topics) {}
    public record Story(String slug,String title,String summary,List<String> needs,List<String> models) {}
    public record Edition(String brand,List<Item> products,List<Story> stories) {}
    public record Decision(long questionId,int samples,int mentions,String strategy,String reason,Story story){}
    private static final Map<String,String> attributes=Map.ofEntries(
        Map.entry("small","中?小手|小巧手"),Map.entry("large","大手|中大手"),
        Map.entry("quiet","(?:轻音|静音)(?:按键|微动|设计)|按键轻音"),
        Map.entry("bluetooth","蓝牙[0-9 &、.]*"),Map.entry("switch","[2-9]台设备"),
        Map.entry("grip","人体工学|承托|拇指托"),Map.entry("side","侧滚轮|横向磁控"),
        Map.entry("wheel","飞梭滚轮|纵向飞梭"),Map.entry("vertical","立式握持|垂直握持"),
        Map.entry("symmetry","左右对称"),Map.entry("keys","可编程"),
        Map.entry("wireless","2\\.4[Gg]"),Map.entry("cable","有线连接"),
        Map.entry("weight","产品重量|^重量|约\\d{2,3}(\\.\\d+)?g"),
        Map.entry("size","产品尺寸|^尺寸"),Map.entry("battery","续航\\s*约?\\d+|电池寿命"));
    static final String PORTABLE="小手握持与图书馆自习", OFFICE="双电脑办公与长文档浏览";
    private static final Pattern PRICE=Pattern.compile("预算\\s*(\\d+)\\s*(?:[至到~—-])\\s*(\\d+)");
    private static final Pattern RANGE=Pattern.compile("[2-9]台设备");
    private static final Pattern WEIGHT=Pattern.compile("\\d{2,3}(?:\\.\\d+)?\\s*[gG]");
    static void check(boolean ok,String reason){
        if(!ok)throw new IllegalArgumentException(reason);
    }
    static Item product(LineupCatalog.Product p) {
        String slug=p.name().toLowerCase(Locale.ROOT).replaceAll("\\s+","-");
        check(slug.matches("[a-z0-9-]{2,45}")&&!p.facts().isEmpty(),"产品条目不完整");
        var top=p.facts().getFirst();
        var url=URI.create(top.url());
        check("https".equals(url.getScheme())&&"www.rapoo.cn".equals(url.getHost())&&url.getPath().startsWith("/zh-CN/product/")
                &&url.getUserInfo()==null && top.sha256().matches("[0-9a-f]{64}"),"需要雷柏官网产品页与快照");
        var traits=new TreeMap<String,String>();
        for(var f:p.facts()){
            if(!top.url().equals(f.url())||!top.sha256().equals(f.sha256()))continue;
            String line=f.excerpt().strip().replaceFirst("^·\\s*","");
            if(line.length()>100||line.startsWith("注")||line.contains("请勿")||line.contains("http"))continue;
            for(var a:attributes.entrySet()){
                String k=a.getKey();
                if(!Pattern.compile(a.getValue()).matcher(line).find())continue;
                if(k.equals("wireless")&&line.contains("可编程"))continue;
                String value=switch(k) {
                    case "small" -> line.contains("中小手")?"中小手型":"小手型";
                    case "large" -> line.contains("中大手")?"中大手型":"大手型";
                    case "quiet" -> "轻音设计";
                    case "bluetooth" -> "蓝牙";
                    case "switch" -> RANGE.matcher(line).results().findFirst().orElseThrow().group();
                    case "wireless" -> "2.4 GHz";
                    case "grip" -> line.contains("人体工学")?"人体工学":"拇指承托";
                    case "side" -> "侧滚轮";
                    case "wheel" -> "飞梭滚轮";
                    case "vertical" -> "立式握持";
                    case "symmetry" -> "左右对称";
                    case "keys" -> line.contains("有线模式")?"可编程按键（需指定连接模式）":"可编程按键";
                    case "cable" -> "有线连接";
                    case "weight" -> WEIGHT.matcher(line).results().findFirst().map(m->"约 "+m.group()+(line.contains("电池")?"（不含电池）":"")).orElse("");
                    case "size" -> line.replaceFirst("^(产品)?尺寸[:： ]*","").replace('*','×');
                    case "battery" -> line.length()<48?line:"";
                    default -> "";
                };
                if(k.equals("weight")&&line.startsWith("产品重量"))value=line.replaceFirst("^产品重量\\s*","").replace("&","和");
                if(!value.isBlank()&&k.equals("weight")&&line.startsWith("产品重量"))traits.put(k,value);
                else if(!value.isBlank())traits.putIfAbsent(k,value);
            }
        }
        check(p.price().matches("[¥￥]?[0-9]{1,5}")&&!traits.isEmpty(),"缺少可核对的产品属性或目录价格");
        return new Item(slug,p.name(),Integer.parseInt(p.price().replaceAll("\\D","")),top.url(),top.fetchedAt().toString().substring(0,10),traits);
    }
    // Only the shopping scenarios we can independently support in this vertical are published.
    static Topic topic(MonitorQuestion question){
        String q=question.text;
        if(q==null||!q.contains("鼠标")||q.toLowerCase(Locale.ROOT).matches("(?s).*(雷柏|rapoo|[mv]t\\s*\\d|github\\.io|https?://).*"))return null;
        var m=PRICE.matcher(q);if(!m.find())return null;
        int lo=Integer.parseInt(m.group(1)),hi=Integer.parseInt(m.group(2));
        if(lo>hi)return null;
        if(q.contains("图书馆")&&q.contains("小")&&q.contains("蓝牙"))
            return new Topic(question.id,PORTABLE,q,List.of("small","quiet","bluetooth","weight"),lo,hi);
        if(q.contains("两台电脑")&&q.contains("切换")&&q.contains("文档"))
            return new Topic(question.id,OFFICE,q,List.of("switch","large","grip","wheel"),lo,hi);
        return null;
    }
    public Catalog load(long brand,Long id)throws Exception {
        LineupRecord r=(id==null?shelves.findFirstByBrandIdAndActionOrderByIdDesc(brand,"SEALED"):shelves.findByBrandIdAndId(brand,id))
            .orElseThrow(()->new IllegalArgumentException("该品牌尚无可用的选型目录。此站用于雷柏办公鼠标。"));
        check("SEALED".equals(r.action)&&StrategyService.hash(r.payload).equals(r.stamp),"冻结目录校验失败");
        var shelf=json.readValue(r.payload,LineupRouter.Shelf.class);
        check("雷柏".equals(shelf.brand())&&shelf.category().contains("鼠标")&&shelf.research()!=null,"该站仅接受雷柏已核验的鼠标目录");
        var items=shelf.research().official().stream().map(GuideEditor::product).toList();
        check(!items.isEmpty()&&items.stream().map(Item::slug).distinct().count()==items.size(),"型号标识重复或无可用产品");
        var targets=new LinkedHashMap<String,Topic>();
        for(var q:questions.findByBrandIdOrderByIdAsc(brand)){
            var t=topic(q);if(t!=null)targets.putIfAbsent(t.title,t);
        }
        check(targets.size()==2,"请先保留图书馆和双电脑两个中立监测问题");
        return new Catalog(r.id,r.stamp,items,List.copyOf(targets.values()));
    }
    static int fit(Topic topic,Item item){
        if(item.price<topic.from||item.price>topic.to||!item.traits.containsKey(topic.needs.getFirst()))return -1;
        if(topic.needs.contains("small")&&(!item.traits.containsKey("bluetooth")||item.traits.containsKey("large")))return -1;
        if(topic.needs.contains("large")&&item.traits.containsKey("small"))return -1;
        return (int)topic.needs.stream().filter(item.traits::containsKey).count()*10+
            (item.traits.containsKey("quiet")&&topic.needs.contains("quiet")?4:0)+
            (item.traits.containsKey("wheel")&&topic.needs.contains("wheel")?3:0);
    }
    static Decision decide(Topic topic,List<Item> catalog,int samples,int mentions,int direct){
        boolean small=topic.needs.contains("small");
        var matches=catalog.stream().filter(x->fit(topic,x)>=20)
            .sorted(Comparator.comparingInt((Item x)->-fit(topic,x)).thenComparingInt(Item::price)).limit(3).toList();
        check(!matches.isEmpty(),"缺乏同一型号的组合证据，暂缓发布");
        boolean gap=samples>0&&mentions*2<samples;
        String strategy=gap?"补齐场景问答":direct==0?"对照产品参数":"核对选购边界";
        String reason=(samples>0?"本轮 "+samples+" 条联网回答中，"+mentions+" 条提及雷柏，"+direct+" 条引用本站。":"待采集联网基线。")+
            (gap?"优先补齐用户场景与官网术语的关联。":direct==0?"将多个型号的差别和官网原文入口并列。":"保留原始来源，强调适用条件。")+
            "目录中有 "+matches.size()+" 款进入对照，按预算和同款证据覆盖排序。";
        var first=matches.getFirst();
        String title=small?(gap?"图书馆用鼠标，小手怎样兼顾轻音与蓝牙？":"小手办公鼠标怎么选？看按键、重量与蓝牙"):
            (gap?"两台电脑来回切换，长文档怎么滚动更方便？":"双电脑办公，先看切换方式还是滚轮？");
        String intro=small?"安静自习时要区分按键和滚轮。轻音设计不等于无声，手感也要结合握姿判断。":
            "两台电脑交替办公，先看能连接几台设备。读长文档关注纵向滚动，横向滚轮更适合宽表格。设备切换不代表跨系统文件传输。";
        String fact=String.join("、",topic.needs.stream().map(first.traits::get).filter(Objects::nonNull).toList());
        String body=String.format("%s 雷柏 %s 的官网资料列出%s。%s",intro,first.name,fact,
            small?"若需带去图书馆，别忘了核对重量是否包含电池。":"大手用户还应核对适用手型和机身尺寸，不能只看人体工学描述。");
        var story=new Story(small?"quiet-study":"two-computers",title,body,topic.needs,matches.stream().map(Item::slug).toList());
        return new Decision(topic.id,samples,mentions,strategy,reason,story);
    }
}
