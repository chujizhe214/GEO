package com.geodemo.web;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.service.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/lab")
public record LabController(WorkspaceAccess access, PublicationRepository pages, QuestionRepository questions,
                            ExperimentRepository experiments, LabService lab, LocalIndex index) {
    public record Run(Long brandId, Long publicationId, Long questionId, int topK) {}

    @GetMapping
    public Map<String,Object> load(@RequestParam Long brandId) {
        access.requireBrand(brandId);
        var corpus=index.corpus(brandId);
        return Map.of("pages",pages.findByBrandIdOrderByIdDesc(brandId),
                "questions",questions.findByBrandIdOrderByIdAsc(brandId),
                "sources",corpus.stream().filter(p->!"LOCAL".equals(p.kind())).count(),
                "runs",experiments.findTop20ByBrandIdOrderByIdDesc(brandId));
    }

    @PostMapping
    public Experiment run(@RequestBody Run request) {
        access.requireBrand(request.brandId);
        if (request.topK<1 || request.topK>8 || request.publicationId==null || request.questionId==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择文章、问题和 1–8 篇检索结果");
        return lab.compare(request.brandId,request.questionId,request.publicationId,request.topK);
    }
}
