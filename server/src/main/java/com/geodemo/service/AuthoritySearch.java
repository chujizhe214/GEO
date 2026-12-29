package com.geodemo.service;

import com.geodemo.config.EngineProperties;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.nio.charset.StandardCharsets;

@Service
public class AuthoritySearch {
    public record Source(String id,String url,String publisher,String title,String date,Instant fetchedAt,
                         String sha256,String status) {}
    public record Quote(String id,String source,List<String> terms,String excerpt) {}
    public record Dossier(String query,String searchStatus,int candidates,List<Source> sources,List<Quote> excerpts) {}
    private static final String PRODUCT="https://www.xiaomiev.com/";
    private static final String LAUNCH="https://price.mofcom.gov.cn/article/yjzx/jmjx/202506/63261.html";
    private static final Map<String,String> HOSTS=Map.of(
            "www.xiaomiev.com","小米汽车官网","price.mofcom.gov.cn","商务部商品价格网",
            "www.news.cn","新华网","www.chinanews.com.cn","中国新闻网","auto.cnr.cn","央广网汽车",
            "auto.people.com.cn","人民网汽车","www.beijing.gov.cn","首都之窗");
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final OpenAiCompatClient client;
    public AuthoritySearch(OpenAiCompatClient client) { this.client=client; }

    // Only fetch ordinary article paths on known HTTPS hosts. Never follow a model's redirect or query string.
    static boolean allowed(String url) {
        if (url==null || url.length()>350) return false;
        try {
            var u=URI.create(url);
            if (!"https".equals(u.getScheme()) || u.getHost()==null || !HOSTS.containsKey(u.getHost())
                    || !u.getHost().equals(u.getRawAuthority()) || u.getRawQuery()!=null || u.getRawFragment()!=null
                    || u.getRawPath().contains("..")) return false;
            if (u.getHost().equals("www.xiaomiev.com")) return Set.of("/yu7","/su7","/pilot").contains(u.getPath())
                    && u.getPath().equals(u.getRawPath());
            return u.getRawPath().matches("/[A-Za-z0-9_/-]+\\.(?:s?html|htm)");
        } catch (IllegalArgumentException e) { return false; }
    }

    public Dossier search(EngineProperties.Engine engine,String vehicle,List<String> gaps) {
        if (!Set.of("YU7","SU7").contains(vehicle)) throw new IllegalArgumentException("未配置该车型资料源");
        String query="小米"+vehicle+" "+String.join(" ",gaps)+"。检索小米汽车官网和权威媒体的车型配置、版本及适用条件，列来源，不要推断实测结果。";
        var web=engine.copy();
        web.setSearch(true);
        var probe=client.chat(web,query);
        var urls=new LinkedHashSet<String>();
        urls.add(PRODUCT+vehicle.toLowerCase(Locale.ROOT));
        if ("YU7".equals(vehicle)) urls.add(LAUNCH);
        if (assistance(gaps)) urls.add(PRODUCT+"pilot");
        for (var link:probe.builtinCitations) {
            if (urls.size()>=5) break;
            if (!allowed(link.url) || link.url.startsWith(PRODUCT)) continue;
            if ((link.title+" "+link.snippet).toUpperCase(Locale.ROOT).contains(vehicle)) urls.add(link.url);
        }
        List<Source> sources=new ArrayList<>();
        List<Quote> quotes=new ArrayList<>();
        for (var url:urls) {
            String id="D"+(sources.size()+1);
            String host=URI.create(url).getHost();
            String label=HOSTS.get(host);
            try {
                var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                        .header("Accept","text/html").header("User-Agent","GEO-Research/1.0").GET().build();
                var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
                byte[] bytes;
                try (var stream=response.body()) {
                    if (response.statusCode()!=200 || !response.headers().firstValue("content-type").orElse("").contains("text/html"))
                        throw new IllegalStateException("未取得网页正文 · HTTP "+response.statusCode());
                    bytes=stream.readNBytes(2_000_001);
                    if (bytes.length>2_000_000) throw new IllegalStateException("来源页面过大");
                }
                var doc=Jsoup.parse(new java.io.ByteArrayInputStream(bytes),null,url);
                doc.select("script,style,header,footer,nav,noscript,form").remove();
                String title=ResearchTools.clip(doc.title(),110);
                String body=doc.body().text();
                var date=Pattern.compile("20[12]\\d[-年/.]\\d{1,2}[-月/.]\\d{1,2}日?").matcher(body);
                String dated=url.equals(LAUNCH)?"2025 年 6 月发布时定价，非现价":url.startsWith(PRODUCT)?"动态车型页 · 按抓取时间核对":
                        date.find()?date.group():"页面未标明，禁作现价依据";
                String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                int before=quotes.size();
                if (body.toUpperCase(Locale.ROOT).contains(vehicle)) {
                    var snippets=url.equals(PRODUCT+"pilot") ? limitations(body,vehicle) : extract(body,vehicle,gaps,url.startsWith(PRODUCT));
                    for (var snippet:snippets) {
                        var tags=gaps.stream().filter(term->matches(term,snippet)).toList();
                        quotes.add(new Quote("F"+(quotes.size()+1),id,tags,snippet));
                    }
                }
                sources.add(new Source(id,url,label,title,dated,Instant.now(),hash,
                        quotes.size()>before?"已取原文":"未找到匹配证据"));
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                sources.add(new Source(id,url,label,"","",Instant.now(),"",
                        e instanceof IllegalStateException ? e.getMessage() : "读取失败，已排除"));
            }
        }
        return new Dossier(query,probe.ok()?"联网检索完成":"联网搜索不可用，已查固定官方来源",
                probe.builtinCitations.size(),sources,quotes);
    }

    static boolean assistance(List<String> gaps) {
        return gaps.stream().anyMatch(Set.of("激光雷达","辅助驾驶","乡镇","硬件","智驾","驾驶","泊车","维修")::contains);
    }
    static List<String> limitations(String body,String vehicle) {
        return Arrays.stream(body.split("(?<=[。！？；])")).map(String::strip)
                .filter(s->s.length()<=220 && (s.contains("驾驶员") && s.contains("控制车辆") || s.contains("驾驶员在驾驶")
                        || s.contains("用户手册") || s.contains(vehicle) && s.contains("后续 OTA") || s.contains("交通状况复杂")))
                .distinct().limit(5).toList();
    }
    private static final Map<String,String> CONCEPTS=Map.ofEntries(
            Map.entry("智驾","辅助驾驶|驾驶员|盲区影像"),Map.entry("辅助驾驶","辅助驾驶|驾驶员|盲区影像"),
            Map.entry("硬件","辅助驾驶硬件|激光雷达|摄像头|毫米波雷达"),Map.entry("驾驶","驾驶员|辅助驾驶|盲区影像|操控"),
            Map.entry("操控","转向|操控|能量回收"),Map.entry("跟手","操控|能量回收"),
            Map.entry("空间","空间|储物|前备箱|后备箱|座椅|收纳"), Map.entry("后排","后排|膝部"),
            Map.entry("补能","充电|快充|高压平台"),Map.entry("快充","充电|快充"),
            Map.entry("充电","充电|快充"),Map.entry("装载","装载|后备箱|前备箱|储物|收纳"),
            Map.entry("舒适","座椅|后排|舒适"),Map.entry("家用","空间|座椅|收纳|储物"),
            Map.entry("续航","续航|CLTC"),Map.entry("价格","定价|售价|万元"));
    static boolean matches(String term,String text) {
        return Pattern.compile(CONCEPTS.getOrDefault(term,Pattern.quote(term))).matcher(text).find();
    }

    static List<String> extract(String text,String vehicle,List<String> gaps,boolean official) {
        List<String> items=new ArrayList<>();
        var seen=new HashSet<String>();
        for (String raw:text.split("(?<=[。！？；])")) {
            String line=raw.strip();
            if (line.length()<12 || line.length()>250 || line.contains("http") || line.contains("耐力挑战")) continue;
            if (!official && !line.toUpperCase(Locale.ROOT).contains(vehicle)) continue;
            if (line.contains("YU7 GT") || line.contains("测试车") || line.contains("竞速")) continue;
            boolean driving=assistance(gaps) && line.matches(".*(辅助驾驶功能不能代替|激光雷达|盲区影像|能量回收|驾驶员).*");
            boolean direct=driving || line.contains(vehicle) || line.contains("充电桩") || line.contains("储物容积") || line.contains("电动前备箱");
            if (!direct && gaps.stream().noneMatch(t->matches(t,line))) continue;
            if (!driving && !line.matches(".*(座椅|前备箱|储物|续航|充电|快充|定价|售价|后排|空间|收纳|补能|舒适|保值).*")) continue;
            if (line.contains("GT") || !seen.add(line)) continue;
            items.add(line);
        }
        items.sort(Comparator.comparingInt((String t)->score(t,gaps,vehicle)).reversed());
        return items.stream().limit(official?12:3).toList();
    }
    private static int score(String text,List<String> gaps,String vehicle) {
        int n=text.contains(vehicle)?4:0;
        if (assistance(gaps) && text.matches(".*(驾驶员|辅助驾驶硬件|激光雷达|盲区影像|能量回收).*")) n+=16;
        if (text.matches(".*\\d+\\s*(L|V|km|万|处|mm).*")) n+=4;
        if (text.contains("充电桩") || text.contains("储物容积") || text.contains("前备箱")) n+=4;
        for (var g:gaps) if (matches(g,text)) n++;
        return n;
    }
}
