package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.Candidate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CandidateRepository extends JpaRepository<Candidate, Long> {

    String SUMMARY_COLUMNS = """
            SELECT c.id AS candidateId, c.name AS name, c.phone AS phone, c.email AS email,
                   c.target_position AS targetPosition, c.created_at AS createdAt,
                   f.flow_id AS flowId, f.status AS status, f.final_grade AS finalGrade, f.final_score AS finalScore
            """;

    String SUMMARY_FROM = """
              FROM candidate c
              LEFT JOIN flow_instance f ON f.id = (
                   SELECT fi.id FROM flow_instance fi WHERE fi.candidate_id = c.id ORDER BY fi.id DESC LIMIT 1
              )
            """;

    String SUMMARY_SCOPE_AND_FILTERS = """
             WHERE (:allCandidates = TRUE OR c.owner_user_id = :ownerUserId OR UPPER(c.email) = UPPER(:email))
               AND (:position IS NULL OR LOCATE(CAST(:position AS BINARY), CAST(c.target_position AS BINARY)) > 0)
               AND (:status IS NULL OR CAST(f.status AS BINARY) = CAST(:status AS BINARY))
               AND (:grade IS NULL OR CAST(f.final_grade AS BINARY) = CAST(:grade AS BINARY))
            """;

    List<Candidate> findByIp(String ip);

    List<Candidate> findByOwnerUserIdOrEmailIgnoreCase(Long ownerUserId, String email);

    List<Candidate> findByOwnerUserId(Long ownerUserId);

    @Query(value = "SELECT COUNT(*) " + SUMMARY_FROM + SUMMARY_SCOPE_AND_FILTERS, nativeQuery = true)
    long countFlowSummaries(@Param("allCandidates") boolean allCandidates, @Param("ownerUserId") Long ownerUserId,
                            @Param("email") String email, @Param("position") String position,
                            @Param("status") String status, @Param("grade") String grade);

    @Query(value = SUMMARY_COLUMNS + SUMMARY_FROM + SUMMARY_SCOPE_AND_FILTERS
            + "ORDER BY c.id DESC LIMIT :limit OFFSET :offset", nativeQuery = true)
    List<CandidateFlowSummary> findFlowSummaryPage(@Param("allCandidates") boolean allCandidates,
            @Param("ownerUserId") Long ownerUserId, @Param("email") String email, @Param("position") String position,
            @Param("status") String status, @Param("grade") String grade, @Param("limit") int limit,
            @Param("offset") long offset);

    /** 本人的投递记录，同一份简历多次投递各占一条。 */
    @Query(value = """
            SELECT f.flow_id AS flowId, f.candidate_id AS candidateId, c.target_position AS targetPosition,
                   f.status AS status, f.current_node AS currentNode, f.final_grade AS finalGrade,
                   f.created_at AS createdAt, f.updated_at AS updatedAt
              FROM candidate c
              JOIN flow_instance f ON f.candidate_id = c.id
             WHERE c.owner_user_id = :ownerUserId OR UPPER(c.email) = UPPER(:email)
             ORDER BY f.id DESC LIMIT :limit
            """, nativeQuery = true)
    List<MyFlowSummary> findMyFlows(@Param("ownerUserId") Long ownerUserId, @Param("email") String email,
                                    @Param("limit") int limit);

    @Query(value = SUMMARY_COLUMNS + SUMMARY_FROM + "WHERE c.ip = :ip ORDER BY c.id DESC", nativeQuery = true)
    List<CandidateFlowSummary> findFlowSummariesByIp(@Param("ip") String ip);
}
