package com.geodemo.repo;

import com.geodemo.domain.LineupRecord;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface LineupRepository extends JpaRepository<LineupRecord,Long> {
    Optional<LineupRecord> findFirstByBrandIdAndActionOrderByIdDesc(Long brand,String action);
    Optional<LineupRecord> findByBrandIdAndId(Long brand,Long id);
    List<LineupRecord> findAllByFinishedAtIsNull();
    @Query("select r.question from LineupRecord r where r.brandId=:brand and r.question is not null")
    List<String> prompts(Long brand);
    interface Summary {
        Long getId();
        Long getShelfId();
        String getQuestion();
        String getAction();
        String getStatus();
        String getProduct();
        String getStamp();
    }
    List<Summary> findByBrandIdAndPlanIdAndDigestOrderByIdDesc(Long brand,Long plan,String digest);
}
