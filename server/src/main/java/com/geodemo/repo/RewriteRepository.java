package com.geodemo.repo;
import com.geodemo.domain.RewriteStudy;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface RewriteRepository extends JpaRepository<RewriteStudy,Long> {
    List<RewriteStudy> findTop10ByBrandIdOrderByIdDesc(Long brandId);
    @Query("select r.snapshot from RewriteStudy r where r.brandId=:brand and r.snapshot is not null")
    List<String> snapshots(Long brand);
    List<RewriteStudy> findByFinishedAtIsNull();
    Optional<RewriteStudy> findByIdAndBrandId(Long id,Long brandId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RewriteStudy r where r.id=:id and r.brandId=:brand")
    Optional<RewriteStudy> lock(Long id,Long brand);
}
