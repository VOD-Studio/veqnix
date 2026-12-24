package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.FlowNodeRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FlowNodeRecordRepository extends JpaRepository<FlowNodeRecord, Long> {

    List<FlowNodeRecord> findByFlowIdOrderByIdAsc(String flowId);

    Optional<FlowNodeRecord> findByFlowIdAndNodeKey(String flowId, String nodeKey);

    void deleteByFlowIdIn(List<String> flowIds);
}
