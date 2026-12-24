package com.lxq.yunmenhu

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject

/** 只保留最近一次后台期间各阶段的时间。没有会话标识、未读数、正文或网络参数。 */
internal class BackgroundReceipt(private val data: JSONObject = JSONObject()) {
    enum class Step(val label: String) {
        LEFT("进入后台"), QUEUED("补收已安排"), REJECTED("补收安排失败"),
        REMOVED("已划掉任务"), STARTED("执行补收"), RECONNECTED("重新连接"),
        FAILED("连接失败"), SYNCED("未读同步成功"), POSTED("已提交通知"), STOPPED("消息服务停止")
    }

    fun record(step: Step, now: Long, process: Long): Boolean {
        if (step == Step.LEFT) data.put("process", process)
        if (!data.has("process")) return false
        // 健康长连接每分钟都会同步，保留第一次成功即可，避免反复写入存储。
        if (step == Step.SYNCED && data.optLong(step.name) > data.optLong(Step.FAILED.name)) return false
        data.put(step.name, now)
        return true
    }

    fun describe(process: Long): String {
        if (!data.has("process")) return ""
        val format = SimpleDateFormat("HH:mm:ss", Locale.CHINA)
        val lines = Step.entries.filter { data.has(it.name) }.sortedBy { data.getLong(it.name) }
            .map { "${format.format(Date(data.getLong(it.name)))}  ${it.label}" }.toMutableList()
        if (data.getLong("process") != process) lines.add("应用进程已重新启动")
        if (data.has(Step.QUEUED.name) && !data.has(Step.STARTED.name)) lines.add("返回前未记录到补收执行")
        return lines.joinToString("\n")
    }

    override fun toString() = data.toString()
}
