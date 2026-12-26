package com.ltyksa.gltuschedule.campus

import com.ltyksa.gltuschedule.model.Course

private fun Course.slot() = "${dayOfWeek.value}/$startIndex/$endIndex"

private fun Course.signature() =
    listOf(name, teacher, slot(), location, credit, (1..30).filter(::occursOnWeek))
        .joinToString("\u001f")

fun Course.asLink(id: Long, scope: String) = Link(id, scope, name, slot(), signature())

data class Change(val local: Course?, val remote: Course?, val link: Link?, val conflict: Boolean) {
    val title
        get() = local?.name ?: remote?.name ?: link!!.name

    val kind
        get() =
            when {
                conflict -> "需选择"
                remote == null -> "移除"
                local == null -> "新增"
                local.signature() == remote.signature() -> "关联"
                else -> "调整"
            }
}

data class Merge(
    val scope: String,
    val before: List<Course>,
    val links: List<Link>,
    val changes: List<Change>,
    val preserved: List<Course>,
) {
    val requiresReview
        get() = links.none { it.scope == scope } || changes.any { it.conflict || it.remote == null }
}

// 先配对完全相同的记录，再按原时段、唯一同名课程匹配。绝不靠列表顺序推断调课。
fun mergeTimetable(
    scope: String,
    local: List<Course>,
    links: List<Link>,
    incoming: List<Course>,
): Merge {
    require(incoming.isNotEmpty())
    val old = links.filter { it.scope == scope }.toMutableList()
    val fresh = incoming.distinctBy { it.signature() }.toMutableList()
    val byId = local.associateBy { it.id }
    val unlinked = local.filter { c -> links.none { it.courseId == c.id } }.toMutableList()
    val changes = mutableListOf<Change>()
    fun pair(key: (Link) -> String) {
        val candidates = fresh.groupBy { key(it.asLink(0, scope)) }
        for ((k, group) in old.groupBy(key)) {
            val previous = group.singleOrNull() ?: continue
            val school = candidates[k]?.singleOrNull() ?: continue
            val current = byId[previous.courseId]
            if (school.signature() != previous.signature) {
                val conflict =
                    current?.signature() != previous.signature &&
                        current?.signature() != school.signature()
                changes += Change(current, school, previous, conflict)
            }
            old.remove(previous)
            fresh.remove(school)
        }
    }
    pair { it.signature }
    pair { it.name + "/" + it.slot }
    pair { it.name }
    for (school in fresh) {
        val exact = unlinked.firstOrNull { it.signature() == school.signature() }
        // 旧版网页导入保留了原始记录。首次预览时标为关联，手动课保持独立。
        if (exact != null) {
            if (exact.raw.isNotBlank()) {
                changes += Change(exact, school, null, false)
                unlinked.remove(exact)
            }
            continue
        }
        val match = unlinked.singleOrNull { it.name == school.name && it.slot() == school.slot() }
        if (match != null) unlinked.remove(match)
        changes += Change(match, school, null, match != null || old.any { it.name == school.name })
    }
    for (link in old + links.filter { it.scope != scope }) {
        val current = byId[link.courseId]
        changes +=
            Change(
                current,
                null,
                link,
                link.scope != scope ||
                    current?.signature() != link.signature ||
                    fresh.any { it.name == link.name },
            )
    }
    return Merge(scope, local, links, changes, unlinked)
}
