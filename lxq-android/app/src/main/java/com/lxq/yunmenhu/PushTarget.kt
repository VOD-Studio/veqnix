package com.lxq.yunmenhu

import org.json.JSONObject

/** JPush passes n_extras as a string or a JSON object. Never follow URLs from an intent. */
internal fun pushTarget(extra: String?, instance: String): String? {
    if (instance.isEmpty() || extra == null || extra.length > 8192) return null
    return runCatching {
        val info = JSONObject(JSONObject(extra).get("n_extras").toString())
        if (info.getString("instance") != instance) return null
        info.getString("chat").takeIf(chatPattern::matches)
    }.getOrNull()
}
