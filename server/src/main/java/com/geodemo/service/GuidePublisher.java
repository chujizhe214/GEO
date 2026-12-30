package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.geodemo.service.GuideEditor.*;

@Service
public record GuidePublisher(LocalIndex index,ObjectMapper json) {
    public static final String URL="https://chujizhe214.github.io/GEO/";
    static final String REMOTE="git@github.com:chujizhe214/GEO.git";
    static final Path ROOT=Path.of(System.getProperty("user.home"),".geodemo");
    static final Path PUB=ROOT.resolve("deskchoice-publish");
    static final String BRANCH="gh-pages";
    public record Release(String version,Instant created,Edition edition,Map<String,List<Integer>> semantic) {}
    public record Verification(Instant checked,boolean live,String reason){}
    // Compute BGE similarities locally. On Pages, a browser combines these real intent vectors with hard filters.
    static final Map<String,String> concepts=Map.ofEntries(
        Map.entry("small","手比较小，想找小手鼠标"),Map.entry("large","手掌偏大，喜欢饱满的大手握感"),
        Map.entry("quiet","图书馆自习，按键尽量轻音安静"),Map.entry("switch","两台电脑之间切换，多设备办公"),
        Map.entry("side","在表格和时间线上左右滚动，侧滚轮"),Map.entry("wheel","快速浏览长网页和文档，飞梭滚轮"),
        Map.entry("grip","右手人体工学，拇指承托"),Map.entry("vertical","垂直鼠标立式握持"),
        Map.entry("bluetooth","笔记本蓝牙连接"),Map.entry("symmetry","左右手对称设计"),
        Map.entry("weight","重量小，通勤出差随身便携"),Map.entry("keys","自定义可编程按键"),
        Map.entry("wireless","2.4G无线连接"),Map.entry("cable","有线接入"),Map.entry("battery","电池续航与充电"));
    Release create(Edition e)throws Exception{
        var inputs=new ArrayList<String>();
        var keys=new ArrayList<>(concepts.keySet());Collections.sort(keys);
        for(var k:keys)inputs.add("为这个句子生成表示以用于检索相关文章："+concepts.get(k));
        for(var p:e.products())inputs.add(p.name()+" 无线办公鼠标 "+String.join("，",p.traits().values()));
        var vectors=index.encode(inputs);
        var weights=new LinkedHashMap<String,List<Integer>>();
        for(int i=0;i<keys.size();i++){
            var sims=new ArrayList<Integer>();
            for(int j=0;j<e.products().size();j++)sims.add((int)Math.round(10000*LocalIndex.cosine(vectors[i],vectors[keys.size()+j])));
            weights.put(keys.get(i),sims);
        }
        return new Release(version(e,weights),Instant.now(),e,weights);
    }
    private String version(Edition e,Map<String,List<Integer>> weights)throws IOException {
        return StrategyService.hash(json.writeValueAsString(e)+"\n"+json.writeValueAsString(weights)+"\n"+templateHash()).substring(0,16);
    }
    private Path source(){
        Path base=Path.of("").toAbsolutePath().normalize();
        if(!Files.isDirectory(base.resolve("public-guide")))base=base.getParent();
        return base.resolve("public-guide");
    }
    private String templateHash()throws IOException{
        var s=new StringBuilder();
        for(var f:List.of("build.mjs","guide.js","guide.css"))s.append(Files.readString(source().resolve(f)));
        return StrategyService.hash(s.toString());
    }
    public Path preview(Long brand){return ROOT.resolve("deskchoice-preview").resolve(String.valueOf(brand));}
    private String command(Path path,Object data,String... args)throws Exception{
        var log=Files.createTempFile("guide-",".log");
        Process proc=null;
        try{
            var pb=new ProcessBuilder(args).directory(path.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            pb.environment().put("GIT_TERMINAL_PROMPT","0");
            proc=pb.start();
            try(var out=proc.getOutputStream()){if(data!=null)json.writeValue(out,data);}
            if(!proc.waitFor(55,TimeUnit.SECONDS)||proc.exitValue()!=0)
                throw new IllegalStateException(args[0].equals("git")?"发布分支校验或同步失败，请检查远端、SSH 和本地分支状态。":"页面生成失败，请检查 Node.js 和目录证据。");
            return Files.readString(log).strip();
        }finally{if(proc!=null&&proc.isAlive())proc.destroyForcibly();Files.deleteIfExists(log);}
    }
    private String git(String... args)throws Exception{
        var cmd=new ArrayList<>(List.of("git","-c","core.sshCommand=ssh -o BatchMode=yes -o ConnectTimeout=15"));
        cmd.addAll(List.of(args));
        return command(PUB,null,cmd.toArray(String[]::new));
    }
    void render(Path path,Release release)throws Exception{
        check(version(release.edition,release.semantic).equals(release.version),"模板或冻结版本已改变，请重新生成草案后再发布");
        Files.createDirectories(path);
        command(source(),release,"node",source().resolve("build.mjs").toString(),path.toAbsolutePath().toString());
        check(Files.readString(path.resolve("index.html")).contains("content=\""+release.version+"\""),"站点版本校验失败");
    }
    public record Publication(String commit,boolean unchanged) {}
    public synchronized Publication publish(Release release,String restoreCommit)throws Exception{
        if(!Files.exists(PUB)){
            Files.createDirectories(ROOT);
            command(ROOT,null,"git","-c","core.sshCommand=ssh -o BatchMode=yes -o ConnectTimeout=15","clone",
                "--single-branch","--branch",BRANCH,REMOTE,PUB.toString());
        }
        check(Files.isDirectory(PUB.resolve(".git"))&&!Files.isSymbolicLink(PUB)
            &&REMOTE.equals(git("remote","get-url","--push","origin"))&&BRANCH.equals(git("branch","--show-current")),"发布目录不是指定的独立分支");
        check(git("status","--porcelain").isEmpty(),"发布目录有待核实改动，已暂停");
        git("fetch","origin",BRANCH);
        git("merge","--ff-only","origin/"+BRANCH);
        check(git("rev-parse","HEAD").equals(git("rev-parse","origin/"+BRANCH)),"发布目录中有未推送提交，请先核查");
        Path manifest=PUB.resolve("version.json");
        if(Files.isRegularFile(manifest)&&!Files.isSymbolicLink(manifest)
              &&release.version.equals(json.readTree(Files.readString(manifest)).path("version").asText())){
            return new Publication(git("rev-parse","HEAD"),true);
        }
        if(restoreCommit!=null){
            check(restoreCommit.matches("[0-9a-f]{40}"),"缺少回退提交");
            git("merge-base","--is-ancestor",restoreCommit,"HEAD");
            check(json.readTree(git("show",restoreCommit+":version.json")).path("version").asText().equals(release.version),"回退版本与历史不符");
            git("restore","--source="+restoreCommit,"--staged","--worktree","--",".nojekyll","index.html","catalog.json",
                "guide.js","guide.css","robots.txt","sitemap.xml","version.json","products","topics");
        }else{
            render(PUB,release);
            // Only retire generated pages in the dedicated checkout. Never clean unrelated files.
            var pages=new HashSet<String>();
            release.edition.products().forEach(p->pages.add("products/"+p.slug()+"/index.html"));
            release.edition.stories().forEach(s->pages.add("topics/"+s.slug()+"/index.html"));
            for(String page:git("ls-files","--","products","topics").lines().toList()){
                if(!page.matches("(?:products|topics)/[a-z0-9-]+/index\\.html")||pages.contains(page))continue;
                Path target=PUB.resolve(page);
                if(!Files.isSymbolicLink(target)&&Files.readString(target).contains("name=\"edition\""))git("rm","--",page);
            }
            git("add","--",".nojekyll","index.html","catalog.json","guide.js","guide.css","robots.txt","sitemap.xml","version.json","products","topics");
        }
        check(!git("diff","--cached","--name-only").isBlank(),"未检测到站点改动");
        git("commit","-qm","publish: DeskChoice "+release.version);
        git("push","origin","HEAD:refs/heads/"+BRANCH);
        return new Publication(git("rev-parse","HEAD"),false);
    }
    static Verification verify(Release r) {
        try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()){
            for(var part:List.of("","products/"+r.edition.products().getFirst().slug()+"/","topics/"+r.edition.stories().getFirst().slug()+"/")){
                var req=HttpRequest.newBuilder(URI.create(URL+part+"?check="+r.version+"-"+System.currentTimeMillis()))
                    .timeout(Duration.ofSeconds(14)).header("Cache-Control","no-cache").GET().build();
                var res=client.send(req,HttpResponse.BodyHandlers.ofString());
                if(res.statusCode()!=200||!res.body().contains("name=\"edition\" content=\""+r.version+"\""))
                    return new Verification(Instant.now(),false,"页面 "+(part.isEmpty()?"首页":part)+" 尚未读到新版本 · HTTP "+res.statusCode());
            }
            return new Verification(Instant.now(),true,"匿名读取首页、产品页和场景页，版本均匹配");
        } catch(Exception e){return new Verification(Instant.now(),false,"匿名访问尚未成功，等待复查");}
    }
}
