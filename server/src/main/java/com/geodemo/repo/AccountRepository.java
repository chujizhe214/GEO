package com.geodemo.repo;

import com.geodemo.domain.WorkspaceAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AccountRepository extends JpaRepository<WorkspaceAccount, Long> {
    Optional<WorkspaceAccount> findByUsername(String username);

    @Query("select count(a) from WorkspaceAccount a join a.brandIds b where b=:brand and a.role=:role and a.username<>:author")
    long countOtherMembers(Long brand, WorkspaceAccount.Role role, String author);
}
