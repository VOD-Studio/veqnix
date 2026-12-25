package com.lxq.cloud.module.resume.dto;

/** 机会刊公开榜单摘要，仅含公开职位资料与投递总数。 */
public record PopularPosition(Long id, String name, String category, String requiredSkills,
                              String salaryRange, String company, String city, String workMode,
                              Long applicationCount) {
}
