package com.ltyksa.gltuschedule.campus

import androidx.room.*
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

enum class Service(val title: String) {
    EXAMS("考试安排"),
    GRADES("成绩查询"),
    UPDATE("课表更新"),
    CREDITS("学分查询"),
}

@Entity(tableName = "campus_exams", primaryKeys = ["owner", "key"])
data class Exam(
    val owner: String,
    val key: String,
    val subject: String,
    val start: String,
    val end: String,
    val room: String,
    val seat: String,
    val minutes: Int = 30,
    val edited: Boolean = false,
    val hidden: Boolean = false,
    val term: String = "",
) {
    fun instant() =
        LocalDateTime.parse(start).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun label() =
        listOf(
                subject,
                start.replace('T', ' '),
                room,
                seat.takeIf { it.isNotBlank() }?.let { "座位 $it" },
            )
            .filterNotNull()
            .filter(String::isNotBlank)
            .joinToString(" · ")
}

@Entity(tableName = "campus_grades", primaryKeys = ["owner", "term", "code", "type"])
data class Grade(
    val owner: String,
    val term: String,
    val code: String,
    val type: String,
    val subject: String,
    val score: String,
    val credits: Double?,
    val point: String,
    val categories: String = "",
) {
    fun passed() =
        score.toDoubleOrNull()?.let { it >= 60 }
            ?: (score in
                setOf(
                    "通过",
                    "合格",
                    "及格",
                    "优秀",
                    "良好",
                    "中等",
                    "优",
                    "良",
                    "中",
                    "及",
                    "免修",
                    "P",
                    "A",
                    "B",
                    "C",
                    "D",
                ))
}

fun List<Grade>.earned() =
    filter { it.passed() }
        .groupBy { it.code }
        .values
        .sumOf { attempts -> attempts.maxOf { it.credits ?: 0.0 } }

fun CreditTarget.progress(grades: List<Grade>): Double? {
    earned?.let {
        return it
    }
    val matching =
        if (label in setOf("毕业学分要求", "合计", "总计", "毕业总学分", "毕业学分要求 · 合计")) grades
        else grades.filter { label.substringAfter(" · ") in it.categories.split('|') }
    return matching
        .takeIf { it.isNotEmpty() && it.none { grade -> grade.passed() && grade.credits == null } }
        ?.earned()
}

@Entity(tableName = "campus_targets", primaryKeys = ["owner", "label"])
data class CreditTarget(
    val owner: String,
    val label: String,
    val required: Double,
    val earned: Double?,
)

// 与 courses 分开保存，手动编辑课程时不会覆盖上一次同步的教务版本。
@Entity(tableName = "campus_links")
data class Link(
    @PrimaryKey val courseId: Long,
    val scope: String,
    val name: String,
    val slot: String,
    val signature: String,
)

@Dao
interface CampusDao {
    @Query("SELECT * FROM campus_exams WHERE owner=:owner AND hidden=0 ORDER BY start")
    fun exams(owner: String): Flow<List<Exam>>

    @Query("SELECT * FROM campus_exams WHERE owner=:owner")
    suspend fun allExams(owner: String): List<Exam>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putExams(items: List<Exam>)

    @Query("DELETE FROM campus_exams WHERE owner=:owner AND term=:term AND edited=0")
    suspend fun removeSyncedExams(owner: String, term: String)

    @Query("SELECT * FROM campus_grades WHERE owner=:owner ORDER BY term DESC, subject")
    fun grades(owner: String): Flow<List<Grade>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putGrades(items: List<Grade>)

    @Query("DELETE FROM campus_grades WHERE owner=:owner AND term IN (:terms)")
    suspend fun removeGrades(owner: String, terms: List<String>)

    @Query("SELECT * FROM campus_targets WHERE owner=:owner ORDER BY label")
    fun targets(owner: String): Flow<List<CreditTarget>>

    @Query("DELETE FROM campus_targets WHERE owner=:owner") suspend fun removeTargets(owner: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTargets(items: List<CreditTarget>)

    @Query("SELECT * FROM campus_links ORDER BY courseId") suspend fun links(): List<Link>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLinks(items: List<Link>)

    @Query("DELETE FROM campus_links WHERE courseId=:id") suspend fun unlink(id: Long)
}
