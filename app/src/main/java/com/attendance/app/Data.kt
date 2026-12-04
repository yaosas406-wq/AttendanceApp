package com.attendance.app

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Employee(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val pin: String,
    val startMin: Int = 480,   // 08:00
    val endMin: Int = 960,     // 16:00
    val graceMin: Int = 10,
    val active: Boolean = true
)

/** type: IN / OUT / ABSENT */
@Entity
data class Punch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val employeeId: Long,
    val time: Long,
    val type: String,
    val lateMin: Int = 0,
    val earlyMin: Int = 0,
    val selfie: String? = null,
    val day: String
)

@Dao
interface AttDao {
    @Upsert suspend fun saveEmployee(e: Employee)
    @Query("UPDATE Employee SET active = 0 WHERE id = :id") suspend fun deactivate(id: Long)
    @Query("SELECT * FROM Employee WHERE active = 1 ORDER BY name") fun employees(): Flow<List<Employee>>
    @Query("SELECT * FROM Employee WHERE active = 1") suspend fun employeesNow(): List<Employee>
    @Insert suspend fun addPunch(p: Punch)
    @Query("SELECT * FROM Punch WHERE day = :day") fun punchesOfDay(day: String): Flow<List<Punch>>
    @Query("SELECT * FROM Punch WHERE employeeId = :id AND day = :day ORDER BY time")
    suspend fun punchesFor(id: Long, day: String): List<Punch>
    @Query("SELECT * FROM Punch WHERE day LIKE :month || '%' ORDER BY day, time")
    suspend fun punchesOfMonth(month: String): List<Punch>
}

@Database(entities = [Employee::class, Punch::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): AttDao
    companion object {
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "attendance.db").build().also { inst = it }
        }
    }
}
