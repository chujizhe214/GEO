package com.geodemo.web;

import com.geodemo.service.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/field")
public record FieldController(FieldService service,WorkspaceAccess access,FieldArticle article,DefenseService defense) {
    @GetMapping public List<JsonNode> history(@RequestParam Long brandId) throws java.io.IOException {
        access.requireBrand(brandId);
        return service.list(brandId);
    }

    @GetMapping(value="/{id}/article",produces="text/html;charset=UTF-8")
    public org.springframework.http.ResponseEntity<String> export(@RequestParam Long brandId,@PathVariable Long id) throws Exception {
        access.requireBrand(brandId);
        return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=index.html")
                .body(article.render(brandId,id));
    }

    @GetMapping(value={"/{id}/report","/{id}/defense"},produces="text/html;charset=UTF-8")
    public org.springframework.http.ResponseEntity<String> defense(@RequestParam Long brandId,@PathVariable Long id,
            @RequestParam(defaultValue="false") boolean download) throws java.io.IOException {
        access.requireBrand(brandId);
        var result=org.springframework.http.ResponseEntity.ok().header("Cache-Control","private, no-store");
        if (download) result.header("Content-Disposition","attachment; filename=GEO-report-"+id+".html");
        return result.body(defense.render(brandId,id));
    }

    @PostMapping public Map<String,Long> run(@RequestBody FieldService.Input input) throws Exception {
        var user=access.requireBrand(input.brandId());
        return Map.of("id",service.run(input,user.id));
    }
}
