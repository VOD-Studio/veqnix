package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.IpRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IpRecordRepository extends JpaRepository<IpRecord, Long> {

    Optional<IpRecord> findByIp(String ip);

    List<IpRecord> findAllByOrderByLastSeenAtDesc();
}
