package com.geodemo.web;

import com.geodemo.service.*;
import com.geodemo.repo.PromptResponseRepository;
import com.geodemo.repo.CitationRepository;
import com.geodemo.domain.Citation;
import java.net.URI;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/strategy/site")
public record GuideController(GuideAgent agent,GuidePublisher publisher,WorkspaceAccess access,PromptResponseRepository responses,CitationRepository citations) {
    @GetMapping
    public GuideAgent.Dashboard home(@RequestParam Long brandId,@RequestParam(required=false) Long id)throws Exception{
        access.requireBrand(brandId);return agent.dashboard(brandId,id);
    }
    @PostMapping("/{action}")
    public Map<String,Long> run(@PathVariable String action,@RequestBody GuideAgent.Request req)throws Exception{
        var user=access.requireBrand(req.brandId());
        try{return Map.of("id",agent.run(req,action,user.id));}
        catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage());}
    }
    public record Reference(String kind,String title,String url,String host) {
        static Reference from(Citation c){
            try{
                var u=URI.create(c.url);
                if(u.getHost()==null||u.getUserInfo()!=null||!("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme())))return null;
                return new Reference(c.origin,c.title,c.url,u.getHost());
            }catch(IllegalArgumentException|NullPointerException e){return null;}
        }
    }
    @GetMapping("/answer/{id}")
    public Map<String,Object> source(@RequestParam Long brandId,@PathVariable Long id){
        access.requireBrand(brandId);
        var r=responses.findById(id).filter(x->x.brandId.equals(brandId)&&x.succeeded()&&!x.demoSeed)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到原始回答"));
        var refs=citations.findByResponseId(id).stream().filter(c->brandId.equals(c.brandId)
            && ("CITED".equals(c.origin)||"SEARCH_RESULT".equals(c.origin))).map(Reference::from).filter(Objects::nonNull).toList();
        return Map.of("text",r.rawAnswer,"question",r.promptText,"sources",refs);
    }
    @GetMapping("/preview/{brand}/**")
    public ResponseEntity<byte[]> preview(@PathVariable Long brand,HttpServletRequest req)throws Exception{
        access.requireBrand(brand);
        String raw=req.getRequestURI();
        String part=raw.substring(raw.indexOf("/preview/"+brand+"/")+("/preview/"+brand+"/").length());
        if(part.isBlank()||part.endsWith("/"))part+="index.html";
        if(!part.matches("(?:(?:products|topics)/[a-z0-9-]+/)?index\\.html|guide\\.(css|js)|(?:version|catalog)\\.json"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var f=publisher.preview(brand).resolve(part);
        if(!Files.isRegularFile(f))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String type=part.endsWith("html")?"text/html":part.endsWith("css")?"text/css":part.endsWith("js")?"application/javascript":"application/json";
        return ResponseEntity.ok().header("Content-Type",type+";charset=utf-8").header("X-Robots-Tag","noindex")
            .header("Cache-Control","no-store").body(Files.readAllBytes(f));
    }
}
