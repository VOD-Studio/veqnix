package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.FlowInstance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FlowInstanceRepository extends JpaRepository<FlowInstance, Long> {

    Optional<FlowInstance> findByFlowId(String flowId);

    List<FlowInstance> findByCandidateId(Long candidateId);

    void deleteByCandidateId(Long candidateId);
}
