package com.geodemo.repo;

import com.geodemo.domain.OptimizationTask;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<OptimizationTask,Long> {
    List<OptimizationTask> findByBrandIdOrderByIdDesc(Long brandId);
    boolean existsByBrandIdAndArticleId(Long brandId,Long articleId);
    Optional<OptimizationTask> findByBrandIdAndId(Long brandId, Long id);
    Optional<OptimizationTask> findByBrandIdAndQuestionIdAndLastResponseId(Long brandId, Long questionId, Long lastResponseId);
    boolean existsByBrandIdAndQuestionId(Long brandId, Long questionId);
}
