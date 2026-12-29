package com.geodemo.repo;

import com.geodemo.domain.AgentRun;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface AgentRunRepository extends JpaRepository<AgentRun, Long> {
    List<AgentRun> findTop16ByBrandIdAndAccountIdOrderByIdDesc(Long brandId, Long accountId);
    Optional<AgentRun> findByIdAndBrandIdAndAccountId(Long id,Long brandId,Long accountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AgentRun r where r.id=:id and r.brandId=:brand and r.accountId=:account")
    Optional<AgentRun> lock(Long id,Long brand,Long account);
}
