package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class Experiment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long brandId;
    public Long questionId;
    public Long publicationId;
    public String model;
    public Instant startedAt = Instant.now();
    public Instant finishedAt;
    @Column(columnDefinition="text") public String snapshot;
}
