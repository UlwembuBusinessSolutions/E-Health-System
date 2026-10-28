package com.company.fingerprint.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FingerprintRepository extends JpaRepository<FingerprintRecord, Long> {
    List<FingerprintRecord> findByUserIdOrderByCreatedAtAsc(String userId);
    boolean existsByUserIdAndFinger(String userId, Finger finger);
}
