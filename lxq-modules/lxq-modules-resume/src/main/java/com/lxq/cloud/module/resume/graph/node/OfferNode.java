package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.OfferInfo;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.cloud.module.resume.repository.OfferInfoRepository;
import com.lxq.cloud.module.resume.service.EmailService;
import com.lxq.cloud.module.resume.service.OfferPdfService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点12：生成 Offer（PDF）并邮件发送给候选人（抄送 HR）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OfferNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final OfferInfoRepository offerInfoRepository;
    private final JobPositionRepository jobPositionRepository;
    private final OfferPdfService offerPdfService;
    private final EmailService emailService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        String jobLine = state.value(FlowKeys.JOB_LINE, "通用岗位");
        String grade = state.value(FlowKeys.GRADE, "B");
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        OfferInfo offer = new OfferInfo();
        offer.setFlowId(flowId);
        offer.setCandidateId(candidateId);
        offer.setPosition(jobLine);
        // 薪资：岗位表薪资范围优先，未配置则按等级给默认
        String salary = jobPositionRepository.findByName(c.getTargetPosition() == null ? "" : c.getTargetPosition())
                .map(p -> p.getSalaryRange())
                .filter(s -> s != null && !s.isBlank())
                .orElse(salaryByGrade(grade));
        offer.setSalary(salary);
        offer.setEntryDate(LocalDate.now().plusDays(14).toString());

        try {
            String pdfPath = offerPdfService.generate(c, offer);
            offer.setPdfPath(pdfPath);
            boolean sent = emailService.sendTemplateMail("offer", c.getEmail(), Map.of(
                    "name", c.getName(),
                    "position", jobLine,
                    "salary", offer.getSalary(),
                    "entryDate", offer.getEntryDate()
            ), new File(pdfPath));
            offer.setEmailSent(sent);
        } catch (Exception e) {
            log.error("Offer 生成/发送失败", e);
            offer.setEmailSent(false);
        }
        offerInfoRepository.save(offer);

        Map<String, Object> map = new HashMap<>();
        if (offer.getPdfPath() != null) map.put(FlowKeys.OFFER_PATH, offer.getPdfPath());
        map.put(FlowKeys.NODE_DETAIL, String.format("Offer 处理结果：岗位=%s 薪资=%s 入职日期=%s 邮件=%s",
                jobLine, offer.getSalary(), offer.getEntryDate(),
                Boolean.TRUE.equals(offer.getEmailSent()) ? "已发送" : "发送失败（详见服务端日志）"));
        map.put(FlowKeys.LOGS, List.of(offer.getPdfPath() == null ? "[Offer] 文件生成失败，未发信" : Boolean.TRUE.equals(offer.getEmailSent()) ? "[Offer] 已发送" : "[Offer] 已生成，邮件未发送成功"));
        return map;
    }

    /** 按等级定薪（可后续挪入规则配置表） */
    private String salaryByGrade(String grade) {
        return switch (grade) {
            case "S" -> "35K×14薪";
            case "A" -> "30K×14薪";
            case "B" -> "25K×13薪";
            default -> "20K×13薪";
        };
    }
}
