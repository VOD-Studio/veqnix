package com.lxq.yunmenhu

enum class Engine {
    UPDATE, PROBE;

    companion object {
        const val MINIMUM = 111
        fun check(version: String?, available: Boolean): Engine {
            val major = version?.substringBefore('.')?.toIntOrNull()
            return if (!available || (major != null && major < MINIMUM)) UPDATE else PROBE
        }
    }
}
