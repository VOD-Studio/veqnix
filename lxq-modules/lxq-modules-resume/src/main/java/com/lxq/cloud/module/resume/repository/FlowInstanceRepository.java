package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.FlowInstance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FlowInstanceRepository extends JpaRepository<FlowInstance, Long> {

    @org.springframework.transaction.annotation.Transactional("resumeTransactionManager")
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true)
    @Query("UPDATE FlowInstance f SET f.status = 'RUNNING' WHERE f.flowId = :id AND f.status = 'WAITING_HUMAN' AND f.currentNode = 'backgroundCheck'")
    int claimReview(@Param("id") String id);

    Optional<FlowInstance> findByFlowId(String flowId);

    List<FlowInstance> findByCandidateId(Long candidateId);

    /** 锁定流程行，使作答保存与提交依次进行。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FlowInstance f WHERE f.flowId = :flowId")
    Optional<FlowInstance> findByFlowIdForUpdate(@Param("flowId") String flowId);

    void deleteByCandidateId(Long candidateId);
}
