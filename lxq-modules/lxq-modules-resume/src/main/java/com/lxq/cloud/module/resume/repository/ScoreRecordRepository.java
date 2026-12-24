package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.ScoreRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScoreRecordRepository extends JpaRepository<ScoreRecord, Long> {

    List<ScoreRecord> findByFlowId(String flowId);

    void deleteByFlowIdIn(List<String> flowIds);
}
