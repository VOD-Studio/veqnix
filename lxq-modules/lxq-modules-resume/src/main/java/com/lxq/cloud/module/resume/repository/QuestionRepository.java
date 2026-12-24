package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.Question;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface QuestionRepository extends JpaRepository<Question, Long> {

    List<Question> findByFlowIdOrderByIdAsc(String flowId);

    void deleteByFlowIdIn(List<String> flowIds);
}
