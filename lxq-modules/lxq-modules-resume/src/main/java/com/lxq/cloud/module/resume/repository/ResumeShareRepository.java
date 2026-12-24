package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.ResumeShare;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ResumeShareRepository extends JpaRepository<ResumeShare, Long> {

    Optional<ResumeShare> findByCandidateId(Long candidateId);

    Optional<ResumeShare> findByShareToken(String shareToken);

    List<ResumeShare> findByCandidateIdIn(Collection<Long> candidateIds);

    void deleteByCandidateId(Long candidateId);
}
