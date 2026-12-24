package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.dto.PopularPosition;
import com.lxq.cloud.module.resume.entity.JobPosition;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface JobPositionRepository extends JpaRepository<JobPosition, Long> {

    Optional<JobPosition> findByName(String name);

    List<JobPosition> findByEnabledTrueOrderByIdAsc();

    List<JobPosition> findByEnabledTrueOrderByIdAsc(Pageable limit);

    Optional<JobPosition> findByIdAndEnabledTrue(Long id);

    @Query("""
            select new com.lxq.cloud.module.resume.dto.PopularPosition(
                p.id, p.name, p.category, p.requiredSkills, p.salaryRange, count(c.id))
            from JobPosition p, Candidate c
            where p.enabled = true and trim(c.targetPosition) = p.name
            group by p.id, p.name, p.category, p.requiredSkills, p.salaryRange
            order by count(c.id) desc, p.id asc
            """)
    List<PopularPosition> findPopular(Pageable limit);
}
