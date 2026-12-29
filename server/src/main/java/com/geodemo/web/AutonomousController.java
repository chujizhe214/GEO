package com.geodemo.web;

import com.geodemo.domain.AgentExperiment;
import com.geodemo.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/strategy/agent")
public record AutonomousController(AutonomousExperiment agent,WorkspaceAccess access,DefenseSession defense) {
    @GetMapping("/brief")
    public DefenseSession.Brief brief(@RequestParam Long brandId, @RequestParam Long planId,
                                      @RequestParam String digest) throws Exception {
        access.requireBrand(brandId);
        return defense.analyze(new AutonomousExperiment.Freeze(brandId,planId,digest));
    }
    @PostMapping("/safeguard")
    public DefenseSession.Check safeguard(@RequestBody AutonomousExperiment.Freeze key) throws Exception {
        access.requireBrand(key.brandId());
        return defense.safeguard(key);
    }
    @GetMapping
    public AutonomousExperiment.Home home(@RequestParam Long brandId)throws Exception {
        access.requireBrand(brandId);
        return agent.home(brandId);
    }
    @GetMapping("/{id}")
    public AgentExperiment get(@RequestParam Long brandId,@PathVariable Long id){
        access.requireBrand(brandId);
        return agent.get(brandId,id);
    }
    @PostMapping
    public Map<String,Long> run(@RequestBody AutonomousExperiment.Request request)throws Exception {
        access.requireBrand(request.brandId());
        return Map.of("id",agent.start(request));
    }
    @PostMapping("/freeze")
    public Map<String,Long> freeze(@RequestBody AutonomousExperiment.Freeze request)throws Exception {
        access.requireBrand(request.brandId());
        return Map.of("id",agent.freeze(request));
    }
}
