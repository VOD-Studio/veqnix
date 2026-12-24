package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.dto.PopularPosition;
import com.lxq.cloud.module.resume.entity.JobPosition;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface JobPositionRepository extends JpaRepository<JobPosition, Long> {

    Optional<JobPosition> findByName(String name);

    List<JobPosition> findByEnabledTrueOrderByIdAsc();

    List<JobPosition> findByEnabledTrueOrderByIdAsc(Pageable limit);

    Optional<JobPosition> findByIdAndEnabledTrue(Long id);

    @Query("""
            select new com.lxq.cloud.module.resume.dto.PopularPosition(
                p.id, p.name, p.category, p.requiredSkills, p.salaryRange,
                p.company, p.city, p.workMode, count(c.id))
            from JobPosition p, Candidate c
            where p.enabled = true and trim(c.targetPosition) = p.name
            group by p.id, p.name, p.category, p.requiredSkills, p.salaryRange, p.company, p.city, p.workMode
            order by count(c.id) desc, p.id asc
            """)
    List<PopularPosition> findPopular(Pageable limit);

    /** 本人收藏的在招职位，最近收藏的在前。下线的职位不返回，重新上线后恢复显示。 */
    @Query(value = """
            SELECT p.* FROM job_position_favorite f
              JOIN job_position p ON p.id = f.position_id AND p.enabled = 1
             WHERE f.user_id = :userId
             ORDER BY f.created_at DESC, f.position_id DESC
            """, nativeQuery = true)
    List<JobPosition> findFavorites(@Param("userId") Long userId);

    @Modifying
    @Transactional("resumeTransactionManager")
    @Query(value = "INSERT IGNORE INTO job_position_favorite (user_id, position_id) VALUES (:userId, :positionId)",
            nativeQuery = true)
    void addFavorite(@Param("userId") Long userId, @Param("positionId") Long positionId);

    @Modifying
    @Transactional("resumeTransactionManager")
    @Query(value = "DELETE FROM job_position_favorite WHERE user_id = :userId AND position_id = :positionId",
            nativeQuery = true)
    void removeFavorite(@Param("userId") Long userId, @Param("positionId") Long positionId);
}
