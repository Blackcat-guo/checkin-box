package com.checkinbox.domain

import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleValidation
import com.checkinbox.engine.RuleValidator

/**
 * 规则的唯一写入通道：任何来源（录制 / 表单 / JSON）都必须过 RuleValidator 才落库。
 */
class RuleRepository(private val siteDao: SiteDao) {

    suspend fun save(site: Site, rule: Rule): RuleValidation {
        val validation = RuleValidator.validate(rule)
        if (validation is RuleValidation.Ok) {
            siteDao.update(site.copy(ruleJson = RuleValidator.encode(validation.rule)))
        }
        return validation
    }

    suspend fun saveRaw(site: Site, raw: String): RuleValidation {
        val validation = RuleValidator.validate(raw)
        if (validation is RuleValidation.Ok) {
            siteDao.update(site.copy(ruleJson = RuleValidator.encode(validation.rule)))
        }
        return validation
    }

    suspend fun clear(site: Site) {
        siteDao.update(site.copy(ruleJson = null))
    }

    fun read(site: Site): Rule? = site.ruleJson?.let { raw ->
        (RuleValidator.validate(raw) as? RuleValidation.Ok)?.rule
    }

    fun readRaw(site: Site): String = site.ruleJson ?: ""
}
