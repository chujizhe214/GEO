package com.geodemo.web;

import java.util.Map;
import com.geodemo.service.*;
import com.geodemo.domain.LineupRecord;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/strategy/agent/lineup")
public record LineupController(LineupExperiment service,WorkspaceAccess access) {
    @GetMapping
    public LineupExperiment.Home home(@RequestParam Long brandId,@RequestParam Long planId,@RequestParam String digest){
        access.requireBrand(brandId);
        return service.home(brandId,planId,digest);
    }
    @GetMapping("/{id}")
    public LineupRecord get(@RequestParam Long brandId,@PathVariable Long id){
        access.requireBrand(brandId);
        return service.get(brandId,id);
    }
    @PostMapping("/freeze")
    public Map<String,Long> freeze(@RequestBody LineupExperiment.Key key)throws Exception{
        access.requireBrand(key.brandId());
        return Map.of("id",service.freeze(key));
    }
    @PostMapping("/research")
    public Map<String,Long> research(@RequestBody LineupExperiment.Key key)throws Exception{
        access.requireBrand(key.brandId());
        return Map.of("id",service.freeze(key,true));
    }
    @PostMapping("/requirements")
    public Map<String,Long> requirements(@RequestBody LineupExperiment.Key key)throws Exception{
        access.requireBrand(key.brandId());
        return Map.of("id",service.freeze(key,true,true));
    }
    @PostMapping("/dialogue")
    public Map<String,Long> dialogue(@RequestBody LineupExperiment.Key key)throws Exception{
        access.requireBrand(key.brandId());
        return Map.of("id",service.freeze(key,true,true,true));
    }
    @PostMapping("/{id}/reply")
    public Map<String,Long> reply(@PathVariable Long id,@RequestBody LineupExperiment.Reply reply)throws Exception{
        access.requireBrand(reply.brandId());
        return Map.of("id",service.resume(id,reply));
    }
    @PostMapping
    public Map<String,Long> run(@RequestBody LineupExperiment.Question q)throws Exception{
        access.requireBrand(q.brandId());
        return Map.of("id",service.start(q));
    }
}
