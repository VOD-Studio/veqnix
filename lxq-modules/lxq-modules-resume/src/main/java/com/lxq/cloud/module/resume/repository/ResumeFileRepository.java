package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.ResumeFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ResumeFileRepository extends JpaRepository<ResumeFile, Long> {

    Optional<ResumeFile> findFirstByCandidateIdOrderByIdAsc(Long candidateId);

    List<ResumeFile> findByCandidateId(Long candidateId);

    List<ResumeFile> findByCandidateIdIn(Collection<Long> candidateIds);

    boolean existsByCandidateId(Long candidateId);

    void deleteByCandidateId(Long candidateId);
}
