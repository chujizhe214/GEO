package com.geodemo.web;

import com.geodemo.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/optimization")
public record OptimizationController(WorkspaceAccess access,OptimizationService studies,DecisionSupport advice) {
    @GetMapping
    public Map<String,Object> list(@RequestParam Long brandId) {
        access.requireBrand(brandId);
        return Map.of("studies",studies.history(brandId));
    }

    @GetMapping("/plan")
    public DecisionSupport.Plan plan(@RequestParam Long brandId) {
        access.requireBrand(brandId);
        return advice.plan(brandId);
    }

    @PostMapping
    public Map<String,Long> start(@RequestBody OptimizationService.Request request) {
        access.requireBrand(request.brandId());
        return Map.of("id",studies.start(request));
    }

    @PostMapping("/{id}/repeat")
    public Map<String,Long> repeat(@PathVariable Long id,@RequestParam Long brandId) {
        access.requireBrand(brandId);
        return Map.of("id",studies.repeat(brandId,id));
    }

    @PostMapping("/{id}/stop")
    public Map<String,Long> stop(@PathVariable Long id,@RequestParam Long brandId) {
        access.requireBrand(brandId);
        studies.stop(brandId,id);
        return Map.of("stopping",id);
    }
}
