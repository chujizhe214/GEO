package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.geodemo.domain.Brand;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import java.security.MessageDigest;
import static com.geodemo.service.AuthoritySearch.*;
import static com.geodemo.service.ResearchTools.clip;

/** Resolve an opaque catalogue index, never a model-supplied URL. All documents stay on the configured site. */
@Service
public class WorkspaceEvidence {
    private final ObjectMapper json;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public WorkspaceEvidence(ObjectMapper json){this.json=json;}
    record Page(String url,Document doc,String sha,Instant at) {
        Source source(String id,String name) {
            return new Source(id,url,name+"官网",clip(doc.title(),140),"官网快照，标价不代表当前成交价",at,sha,"已取原文");
        }
    }
    record Product(String name,String url,String price,String original) {}
    record Catalog(Page page,List<Product> products) {}
    record Selection(String name,String url,String description,Dossier dossier) {}
    static boolean acceptable(String site,String url){
        try {
            var root=URI.create(site);
            var u=URI.create(url);
            String h=u.getHost();
            return h!=null && h.equalsIgnoreCase(root.getHost()) && h.equals(u.getRawAuthority())
                    && h.matches("(?i)[a-z0-9][a-z0-9.-]+\\.[a-z]{2,24}") && !h.matches("(?i).*\\.(local|internal|localhost|home|lan)")
                    && "https".equals(u.getScheme()) && u.getRawQuery()==null && u.getRawFragment()==null
                    && url.length()<400 && !u.getRawPath().contains("..")
                    && u.getRawPath().matches("[/a-zA-Z0-9._~-]*");
        }catch(RuntimeException e){return false;}
    }
    static String root(String website){
        String s=Objects.toString(website,"").strip().replaceFirst("^http://","https://");
        if(!s.contains("://"))s="https://"+s;
        if(!acceptable(s,s))throw new IllegalArgumentException("请在工作台配置公开可访问的 HTTPS 官网或产品目录，不要带参数");
        return s;
    }
    Page get(String site,String url) {
        if(!acceptable(site,url))throw new IllegalArgumentException("资料地址不属于工作台官网");
        var uri=URI.create(url);
        try{
            for(var ip:InetAddress.getAllByName(uri.getHost())){
                if(ip.isAnyLocalAddress() || ip.isSiteLocalAddress() || ip.isLoopbackAddress()
                        || ip.isLinkLocalAddress() || ip.isMulticastAddress() || (ip.getAddress().length==16 && (ip.getAddress()[0]&254)==252)
                        || ip.getHostAddress().matches("100\\.(?:6[4-9]|[78]\\d|9\\d|1[01]\\d|12[0-7])\\..*"))
                    throw new IllegalArgumentException("仅允许访问公网官网");
            }
            var req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(12)).header("Accept","text/html")
                    .header("User-Agent","GEO-Research/1.0").GET().build();
            var res=client.send(req,HttpResponse.BodyHandlers.ofInputStream());
            byte[] bytes;
            try(var stream=res.body()){
                if(res.statusCode()!=200 || !res.headers().firstValue("Content-Type").orElse("").contains("text/html"))
                    throw new IllegalArgumentException("官网未返回正文，HTTP "+res.statusCode()+"。请配置最终产品页地址");
                bytes=stream.readNBytes(3000001);
            }
            if(bytes.length>3000000)throw new IllegalArgumentException("官网页面超过 3 MB，请改用具体产品页");
            var doc=Jsoup.parse(new java.io.ByteArrayInputStream(bytes),null,url);
            return new Page(url,doc,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),Instant.now());
        }catch(IllegalArgumentException e){throw e;}
        catch(Exception e){throw new IllegalArgumentException("官网读取失败，请检查地址及网络 · "+e.getClass().getSimpleName());}
    }
    private static String clean(String value){
        return value.replaceAll("[\\p{Cf}\\u00ad]","").replaceAll("[\\s\\u00a0]+"," ").strip();
    }
    private static String field(JsonNode n,String... keys){
        for(String k:keys)if(!n.path(k).asText("").isBlank())return n.get(k).asText().strip();
        return "";
    }
    private void add(Map<String,Product> products,String site,String name,String path,String price,String proof){
        if(name.isBlank()||name.length()>80||path.isBlank()||products.size()>=120)return;
        try{
            String url=URI.create(site).resolve(path).toString();
            if(acceptable(site,url) && !url.matches("(?i).*\\.(png|svg|jpg|pdf|zip|mp4)$"))
                products.putIfAbsent(url,new Product(clean(name),url,price,proof));
        }catch(IllegalArgumentException ignored){}
    }
    private void structured(JsonNode n,String site,Map<String,Product> products,int depth){
        if(depth>12||!n.isContainerNode()||products.size()>=120)return;
        if(n.isObject()){
            var data=n.has("data")?n.path("data"):n;
            var name=field(n,"productTitle","productName","name","title");
            var link=field(n,"productLink","url","href","link");
            if(!name.isBlank()&&!link.isBlank()){
                var priceNode=data.has("offers")?data.path("offers"):data;
                var price=field(priceNode,"price","lowPrice");
                if(!price.matches("\\d{1,8}(?:\\.\\d{1,2})?"))price="";
                String proof="";
                if(!price.isBlank()){
                    String key=priceNode.has("price")?"price":"lowPrice";
                    proof="\""+(n.has("productTitle")?"productTitle":n.has("productName")?"productName":n.has("name")?"name":"title")+
                            "\":"+json.valueToTree(name)+" … \""+key+"\":"+priceNode.get(key);
                }
                add(products,site,name,link,price,proof);
            }
        }
        for(var child:n)structured(child,site,products,depth+1);
    }
    List<Product> products(String site,Document doc){
        var m=new LinkedHashMap<String,Product>();
        for(var element:doc.select("script[type=application/ld+json], [data-config], [data-products]")){
            String raw=element.tagName().equals("script")?element.data():element.attr(element.hasAttr("data-config")?"data-config":"data-products");
            if(raw.length()>450000)continue;
            try{structured(json.readTree(raw),site,m,0);}catch(Exception ignored){}
        }
        // Some catalogues link only the product image. Keep the model from its
        // alt text and the locale of the current catalogue, never a redirect host.
        String locale=doc.select("html[lang]").attr("lang");
        String prefix="/"+locale+"/";
        boolean localized=locale.matches("[a-z]{2}-[A-Z]{2}") && URI.create(site).getPath().startsWith(prefix);
        for(var link:doc.select("a[href]")){
            String t=link.text().isBlank()?link.attr("title"):link.text();
            String path=link.attr("href");
            if(t.isBlank() && link.select("img[alt]").size()==1 &&
                    path.matches("/(?:products?|items?)/[a-zA-Z0-9._~-]+/?") &&
                    acceptable(site,link.absUrl("href"))){
                t=link.select("img[alt]").attr("alt").strip();
                if(!t.isEmpty())add(m,site,t,localized ? prefix+path.substring(1) : path,"","");
                continue;
            }
            if(t.isBlank() || t.matches("了解更多|购买|登录|注册|更多|立即购买|详情"))continue;
            if(path.startsWith("#") || !link.absUrl("href").startsWith(site))continue;
            add(m,site,t,path,"","");
        }
        add(m,site,doc.title(),site,"","");
        return List.copyOf(m.values());
    }
    Catalog discover(Brand b){
        var site=root(b.website);
        var page=get(site,site);
        var items=products(site,page.doc);
        if(items.isEmpty())throw new IllegalArgumentException("官网未发现产品目录，请将工作台官网设为具体产品页");
        return new Catalog(page,items);
    }
    static List<String> paragraphs(Document doc){
        doc.select("script,style,header,footer,nav,noscript,form,sup,button,.cookie-banner").remove();
        var out=new LinkedHashSet<String>();
        for(var el:doc.select("p,li,dd,tr,h2,h3,div,section,article")){
            String text=clean(el.text());
            // Short, standalone specification lines often carry weight or fit.
            int min=el.is("p,li,dd,tr") ? 8 : 15;
            if(text.length()>=min && text.length()<=320 && !text.matches("(?i).*(cookie|网站地图|版权所有|隐私政策|隐私声明|消费者业务网站).*"))out.add(text);
        }
        return List.copyOf(out);
    }
    private static List<String> tags(String s,List<String> terms){
        return terms.stream().filter(t->s.toLowerCase(Locale.ROOT).contains(t.toLowerCase(Locale.ROOT))).distinct().toList();
    }
    Selection collect(Brand b,Catalog catalog,int index,List<String> terms,String question){
        if(index<0 || index>=catalog.products.size())throw new IllegalArgumentException("未找到与任务匹配的官网产品，未生成文章");
        var product=catalog.products.get(index);
        String site=catalog.page.url;
        Page page=catalog.page;
        if(!product.url.equals(site)){
            boolean directory=site.endsWith("/") && !product.url.endsWith("/") && !product.url.substring(product.url.lastIndexOf('/')).contains(".");
            String preferred=product.url+(directory?"/":"");
            try{ page=get(site,preferred); }
            catch(IllegalArgumentException e){
                if(product.url.endsWith("/"))throw e;
                page=get(site,directory?product.url:product.url+"/");
            }
        }
        String title=clean(page.doc.title());
        String name=product.name;
        if(!StrategyPolicy.normalize(title).contains(StrategyPolicy.normalize(name))){
            if(!StrategyPolicy.normalize(page.doc.body().text()).contains(StrategyPolicy.normalize(name)))
                throw new IllegalArgumentException("产品名称与官网正文不符，请使用具体产品页");
        }
        var description=clean(page.doc.select("meta[name=description],meta[property=og:description]").attr("content"));
        var pages=new ArrayList<Page>();pages.add(page);
        var detail=page.doc.select("a[href]").stream().filter(a->a.text().matches(".*(规格参数|技术规格|详细参数|技术参数|规格详情).*"))
                .map(a->a.absUrl("href")).filter(u->acceptable(site,u)&&u.startsWith(pageUrl(product.url))&&!u.equals(product.url)).findFirst();
        if(detail.isPresent())try{
            var spec=get(site,detail.get());
            if(StrategyPolicy.normalize(spec.doc.title()).contains(StrategyPolicy.normalize(name)))pages.add(spec);
        }catch(IllegalArgumentException ignored){}
        var sources=new ArrayList<Source>();var excerpts=new ArrayList<Quote>();
        for(var pg:pages){
            String id="D"+(sources.size()+1);
            sources.add(pg.source(id,b.name));
            var ranked=paragraphs(pg.doc).stream().filter(s->!tags(s,terms).isEmpty())
                    .sorted(Comparator.<String>comparingInt(s->tags(s,terms).size()).reversed().thenComparingInt(s->Math.abs(s.length()-100))).toList();
            var selected=new ArrayList<String>();
            for(var term:terms) ranked.stream().filter(s->s.contains(term)).findFirst().ifPresent(s->{if(!selected.contains(s))selected.add(s);});
            for(var s:ranked)if(selected.stream().noneMatch(x->x.contains(s)||s.contains(x)))selected.add(s);
            for(var s:selected.stream().limit(10).toList())
                excerpts.add(new Quote("F"+(excerpts.size()+1),id,tags(s,terms),s));
        }
        if(!product.original.isBlank()){
            var source=catalog.page.source("D"+(sources.size()+1),b.name);
            sources.add(source);
            excerpts.add(new Quote("F"+(excerpts.size()+1),source.id(),List.of("目录标价"),product.original));
        }
        if(description.isBlank()&&!excerpts.isEmpty())description=excerpts.getFirst().excerpt();
        if(description.isBlank()||excerpts.size()<2||excerpts.stream().noneMatch(q->q.source().equals("D1")))
            throw new IllegalArgumentException("缺少两条可核验的产品原文，请补充与问题相关的官网产品页");
        return new Selection(name,page.url,clip(description,600),new Dossier(question,"已从官网目录选取 "+name,catalog.products.size(),sources,excerpts));
    }
    private static String pageUrl(String url){return url.endsWith("/")?url:url+"/";}
}
