package com.justcolaboy.boardnote.data

internal enum class AiRecovery {
    Network, Timeout, TeamQuota, Rate, Invite, Reauthenticate, Closed, Settings, Unavailable
}

internal fun classifyAiFailure(status: Int, error: String?, trial: Boolean): AiError {
    val recovery = when {
        trial && (error == "trial_quota" || error == "quota") -> AiRecovery.TeamQuota
        error == "rate" || status == 429 -> AiRecovery.Rate
        trial && (error == "trial_closed" || status == 410) -> AiRecovery.Closed
        trial && (error == "invite" || status == 428) -> AiRecovery.Invite
        trial && (error == "token" || status == 401) -> AiRecovery.Reauthenticate
        !trial && status in listOf(401, 403, 404) -> AiRecovery.Settings
        status == 504 -> AiRecovery.Timeout
        else -> null
    }
    if (recovery != null) return AiError(recoveryHint(recovery), status, recovery)
    return when (status) {
        400 -> AiError("整理服务无法处理此请求", status)
        413 -> AiError("这页内容太长，请分开整理", status)
        422 -> AiError("模型没有生成完整结果，可重试", status)
        else -> AiError("云端整理服务暂时不可用，请稍后重试", status, AiRecovery.Unavailable)
    }
}

internal fun recoveryHint(recovery: AiRecovery): String = when (recovery) {
    AiRecovery.Network -> "连接不上整理服务，请检查网络后重试。已保存内容仍可查看。"
    AiRecovery.Timeout -> "云端整理超时，请检查网络后重试。已保存内容仍可查看。"
    AiRecovery.TeamQuota -> "团队或本机闭测额度已用完，请联系团队管理员。已保存内容仍可查看。"
    AiRecovery.Rate -> "模型服务请求过于频繁，请稍后手动重试。"
    AiRecovery.Invite -> "需要有效的团队邀请码，请向管理员核对。"
    AiRecovery.Reauthenticate -> "团队凭证已失效，请重新输入邀请码。"
    AiRecovery.Closed -> "本轮团队闭测已结束，已保存内容仍可查看和导出。"
    AiRecovery.Settings -> "请检查自定义模型的服务地址和访问令牌。"
    AiRecovery.Unavailable -> "云端整理服务暂时不可用，请稍后重试。"
}
