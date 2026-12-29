package com.geodemo.web;

import com.geodemo.service.*;
import com.geodemo.domain.StrategyPlan;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.Map;

@RestController
@RequestMapping("/api/strategy")
public record StrategyController(StrategyService strategy, WorkspaceAccess access) {
    @GetMapping
    public StrategyService.Home home(@RequestParam Long brandId,@RequestParam(required=false) Long studyId) throws Exception {
        access.requireBrand(brandId);
        return strategy.home(brandId,studyId);
    }
    @GetMapping("/monitor")
    public StrategyService.Monitoring monitor(@RequestParam Long brandId,@RequestParam Long planId)throws Exception{
        access.requireBrand(brandId);
        return strategy.monitor(brandId,planId);
    }

    @PostMapping("/prepare")
    public StrategyPlan prepare(@RequestParam Long brandId,@RequestParam Long studyId) throws Exception {
        access.requireBrand(brandId);
        return strategy.prepare(brandId,studyId);
    }
    @PostMapping("/compare")
    public Map<String,Long> run(@RequestBody StrategyService.Request request) throws Exception {
        access.requireBrand(request.brandId());
        return Map.of("id",strategy.start(request));
    }
    @PostMapping("/refine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void refine(@RequestParam Long brandId,@RequestParam Long planId) throws Exception {
        access.requireBrand(brandId);
        strategy.refine(brandId,planId);
    }
    @PostMapping("/rollback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rollback(@RequestParam Long brandId,@RequestParam Long planId) throws Exception {
        access.requireBrand(brandId);
        strategy.rollback(brandId,planId);
    }
}
