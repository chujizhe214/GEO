package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class StrategyTrial {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long planId,brandId;
    public Instant startedAt=Instant.now(),finishedAt;
    @Column(length=800) public String question;
    public String status,mode,model,eligibility,action,reason,digest;
    public boolean independent;
    public int calls;
    @Column(columnDefinition="text") public String snapshot;
}
