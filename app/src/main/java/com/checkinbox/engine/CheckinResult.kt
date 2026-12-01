package com.checkinbox.engine

import com.checkinbox.data.CheckinStatus

/** 一次签到的判定结果。UNKNOWN 表示"已提交但结果未知"，重试前必须先确认，避免重复签到。 */
sealed interface CheckinResult {
    val status: String
    val message: String

    data class Success(override val message: String = "") : CheckinResult {
        override val status: String = CheckinStatus.SUCCESS
    }

    data class Already(override val message: String = "") : CheckinResult {
        override val status: String = CheckinStatus.ALREADY
    }

    data class NeedLogin(override val message: String = "需要重新登录") : CheckinResult {
        override val status: String = CheckinStatus.NEED_LOGIN
    }

    data class Failed(override val message: String) : CheckinResult {
        override val status: String = CheckinStatus.FAILED
    }

    data class Unknown(override val message: String) : CheckinResult {
        override val status: String = CheckinStatus.UNKNOWN
    }

    data class Skipped(override val message: String) : CheckinResult {
        override val status: String = CheckinStatus.SKIPPED
    }
}
