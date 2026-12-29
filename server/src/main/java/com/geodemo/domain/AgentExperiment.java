package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** One teacher question. A blind run points to the immutable draft of a prior exploration. */
@Entity
@Table(indexes=@Index(name="idx_agent_experiment_brand", columnList="brand_id,id"))
public class AgentExperiment {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="brand_id",nullable=false) public Long brandId;
    public Long planId,parentId;
    public Instant startedAt=Instant.now(),finishedAt;
    @Column(length=500) public String question;
    public String digest,draftHash,model,status,action,stageState;
    @Column(columnDefinition="text") public String reason;
    public int step,calls;
    public boolean live,independent;
    @Column(columnDefinition="boolean default false",nullable=false)
    public boolean learning;
    @Column(columnDefinition="integer default 0",nullable=false)
    public int roundNo;
    @Column(columnDefinition="text") public String snapshot;
}
