package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.OfferInfo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OfferInfoRepository extends JpaRepository<OfferInfo, Long> {

    Optional<OfferInfo> findByFlowId(String flowId);

    void deleteByFlowIdIn(List<String> flowIds);
}
