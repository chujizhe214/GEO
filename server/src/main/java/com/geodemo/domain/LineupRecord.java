package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** Separate ledger. A multi-product trial must never train a single-product policy. */
@Entity
@Table(indexes=@Index(name="idx_lineup_plan",columnList="brand_id,plan_id,id"))
public class LineupRecord {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="brand_id",nullable=false) public Long brandId;
    @Column(name="plan_id",nullable=false) public Long planId;
    public Long shelfId,referenceId;
    public String digest,stamp,model,status,action,product;
    public Instant startedAt=Instant.now(),finishedAt;
    public int step,calls;
    @Column(length=500) public String question;
    @Column(columnDefinition="text") public String reason;
    @Column(columnDefinition="text") public String payload;
}
