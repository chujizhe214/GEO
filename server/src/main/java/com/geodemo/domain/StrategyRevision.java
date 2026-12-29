package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** The exact plan from a previous evaluation round. No question may rewrite this archive. */
@Entity
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"plan_id","digest"}))
public class StrategyRevision {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long brandId;
    @Column(name="plan_id") public Long planId;
    public String digest,reason;
    public Instant createdAt,retiredAt;
    @Column(columnDefinition="text",updatable=false) public String snapshot;
}
