package com.geodemo.domain;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class FieldStudy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long brandId,selected,control,publicationId,rewriteId,articleId,orderId;
    public String status;
    public Instant startedAt=Instant.now(),registeredAt;
    public boolean running;
    @Column(columnDefinition="text") public String snapshot;
    @Column(length=1000) public String url;
}
