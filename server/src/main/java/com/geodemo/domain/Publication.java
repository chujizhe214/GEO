package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class Publication {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(unique = true, nullable = false) public Long articleId;
    public Long brandId;
    public Long orderId;
    public String title;
    @Column(columnDefinition = "text") public String body;
    public Instant publishedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);

    public String path() { return "/read/" + id; }
}
