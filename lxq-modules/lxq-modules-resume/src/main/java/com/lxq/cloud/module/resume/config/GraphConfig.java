package com.lxq.cloud.module.resume.config;

import org.springframework.beans.factory.annotation.Qualifier;
import com.alibaba.cloud.ai.graph.CompileConfig;
import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.KeyStrategy;
import com.alibaba.cloud.ai.graph.KeyStrategyFactory;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.checkpoint.config.SaverConfig;
import com.alibaba.cloud.ai.graph.checkpoint.savers.mysql.CreateOption;
import com.alibaba.cloud.ai.graph.checkpoint.savers.mysql.MysqlSaver;
import com.alibaba.cloud.ai.graph.exception.GraphStateException;
import com.alibaba.cloud.ai.graph.state.strategy.AppendStrategy;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.graph.FlowNodes;
import com.lxq.cloud.module.resume.graph.NodeStatusDecorator;
import com.lxq.cloud.module.resume.graph.node.AggregateNode;
import com.lxq.cloud.module.resume.graph.node.BackgroundCheckNode;
import com.lxq.cloud.module.resume.graph.node.DecisionNode;
import com.lxq.cloud.module.resume.graph.node.EvaluateNode;
import com.lxq.cloud.module.resume.graph.node.ExtractNode;
import com.lxq.cloud.module.resume.graph.node.FilterNode;
import com.lxq.cloud.module.resume.graph.node.GradeExamNode;
import com.lxq.cloud.module.resume.graph.node.OfferNode;
import com.lxq.cloud.module.resume.graph.node.ParallelScoreNode;
import com.lxq.cloud.module.resume.graph.node.QuestionNode;
import com.lxq.cloud.module.resume.graph.node.RejectNode;
import com.lxq.cloud.module.resume.graph.node.ConfirmExtractNode;
import com.lxq.cloud.module.resume.graph.node.RouteNode;
import com.lxq.cloud.module.resume.graph.node.WrittenExamNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.alibaba.cloud.ai.graph.action.AsyncEdgeAction.edge_async;
import static com.alibaba.cloud.ai.graph.action.AsyncNodeAction.node_async;

/**
 * HR 筛选流程 StateGraph 定义：
 * <pre>
 * START → extract → filter ─┬ fail → reject → END
 *                           └ pass → evaluate → route → parallelScore → aggregate
 *                           → genQuestions → writtenExam(HITL挂起点) → gradeExam
 *                           → decision ─┬ fail → reject → END
 *                                       └ pass → backgroundCheck ─┬ fail → reject
 *                                                                 └ pass → offer → END
 * </pre>
 * checkpoint 使用 MysqlSaver 持久化，支持应用重启后 HITL 断点续传。
 */
@Configuration
public class GraphConfig {

    @Bean
    public CompiledGraph hrScreeningGraph(@Qualifier("resumeDataSource") DataSource dataSource,
                                          NodeStatusDecorator decorator,
                                          ExtractNode extractNode,
                                          FilterNode filterNode,
                                          EvaluateNode evaluateNode,
                                          RouteNode routeNode,
                                          ParallelScoreNode parallelScoreNode,
                                          AggregateNode aggregateNode,
                                          QuestionNode questionNode,
                                          WrittenExamNode writtenExamNode,
                                          GradeExamNode gradeExamNode,
                                          ConfirmExtractNode confirmExtractNode,
                                          DecisionNode decisionNode,
                                          BackgroundCheckNode backgroundCheckNode,
                                          OfferNode offerNode,
                                          RejectNode rejectNode) throws GraphStateException {
        // 状态 schema：HITL 断点恢复时只有注册的 key 才会从 checkpoint 还原，必须全部登记；
        // 日志 key 追加合并，其余 key 覆盖
        KeyStrategyFactory keyStrategyFactory = () -> {
            Map<String, KeyStrategy> strategies = new HashMap<>();
            for (String key : List.of(FlowKeys.FLOW_ID, FlowKeys.CANDIDATE_ID, FlowKeys.RESUME_TEXT,
                    FlowKeys.PROFILE, FlowKeys.FILTER_PASSED, FlowKeys.REJECT_REASON, FlowKeys.MATCH_SCORE,
                    FlowKeys.WEAK_POINTS, FlowKeys.JOB_LINE, FlowKeys.SCORES, FlowKeys.TOTAL_SCORE,
                    FlowKeys.EXAM_SCORE, FlowKeys.FINAL_SCORE, FlowKeys.GRADE, FlowKeys.DECISION_PASSED,
                    FlowKeys.BG_RESULT, FlowKeys.OFFER_PATH, FlowKeys.HUMAN_CONFIRMED,
                    FlowKeys.EXTRACT_MISMATCH, FlowKeys.EXTRACT_CONFIRMED)) {
                strategies.put(key, new ReplaceStrategy());
            }
            strategies.put(FlowKeys.LOGS, new AppendStrategy());
            return strategies;
        };
        StateGraph graph = new StateGraph("hr-screening", keyStrategyFactory);

        graph.addNode("extract", node_async(decorator.wrap("extract", extractNode)));
        graph.addNode("confirmExtract", node_async(decorator.wrap("confirmExtract", confirmExtractNode)));
        graph.addNode("filter", node_async(decorator.wrap("filter", filterNode)));
        graph.addNode("evaluate", node_async(decorator.wrap("evaluate", evaluateNode)));
        graph.addNode("route", node_async(decorator.wrap("route", routeNode)));
        graph.addNode("parallelScore", node_async(decorator.wrap("parallelScore", parallelScoreNode)));
        graph.addNode("aggregate", node_async(decorator.wrap("aggregate", aggregateNode)));
        graph.addNode("genQuestions", node_async(decorator.wrap("genQuestions", questionNode)));
        graph.addNode("writtenExam", node_async(decorator.wrap("writtenExam", writtenExamNode)));
        graph.addNode("gradeExam", node_async(decorator.wrap("gradeExam", gradeExamNode)));
        graph.addNode("decision", node_async(decorator.wrap("decision", decisionNode)));
        graph.addNode("backgroundCheck", node_async(decorator.wrap("backgroundCheck", backgroundCheckNode)));
        graph.addNode("offer", node_async(decorator.wrap("offer", offerNode)));
        graph.addNode("reject", node_async(decorator.wrap("reject", rejectNode)));

        graph.addEdge(StateGraph.START, "extract");
        // 提取信息与表单不一致 → 先人工确认；一致 → 直接初筛
        graph.addConditionalEdges("extract",
                edge_async(state -> state.value(FlowKeys.EXTRACT_MISMATCH, false) ? "mismatch" : "match"),
                Map.of("mismatch", "confirmExtract", "match", "filter"));
        graph.addEdge("confirmExtract", "filter");
        graph.addConditionalEdges("filter",
                edge_async(state -> state.value(FlowKeys.FILTER_PASSED, false) ? "pass" : "fail"),
                Map.of("pass", "evaluate", "fail", "reject"));
        graph.addEdge("evaluate", "route");
        graph.addEdge("route", "parallelScore");
        graph.addEdge("parallelScore", "aggregate");
        graph.addEdge("aggregate", "genQuestions");
        graph.addEdge("genQuestions", "writtenExam");
        graph.addEdge("writtenExam", "gradeExam");
        graph.addEdge("gradeExam", "decision");
        graph.addConditionalEdges("decision",
                edge_async(state -> state.value(FlowKeys.DECISION_PASSED, false) ? "pass" : "fail"),
                Map.of("pass", "backgroundCheck", "fail", "reject"));
        graph.addConditionalEdges("backgroundCheck",
                edge_async(state -> state.value(FlowKeys.BG_RESULT, "").startsWith("PASS") ? "pass" : "fail"),
                Map.of("pass", "offer", "fail", "reject"));
        graph.addEdge("offer", StateGraph.END);
        graph.addEdge("reject", StateGraph.END);

        MysqlSaver saver = MysqlSaver.builder()
                .dataSource(dataSource)
                .createOption(CreateOption.CREATE_IF_NOT_EXISTS)
                .build();
        CompileConfig compileConfig = CompileConfig.builder()
                .saverConfig(SaverConfig.builder().register(saver).build())
                // HITL：笔试作答前挂起（等候选人交卷自动恢复）；信息不一致时在确认节点前挂起（等用户确认）
                .interruptBefore(FlowNodes.HITL_NODE, FlowNodes.HITL_EXTRACT_NODE, "backgroundCheck")
                .build();
        return graph.compile(compileConfig);
    }
}
