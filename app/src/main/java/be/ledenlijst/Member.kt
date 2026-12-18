package be.ledenlijst

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "members")
data class Member(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val voornaam: String = "",
    val naam: String = "",
    val gsm: String = "",
    val telefoon: String = "",
    val email: String = "",
    val geboortedatum: String = "", // ISO: yyyy-MM-dd
    val adres: String = "",
    val postcode: String = "",
    val gemeente: String = "",
    val vrijwilliger: Boolean = false
)

@Dao
interface MemberDao {
    @Query("SELECT * FROM members ORDER BY naam COLLATE NOCASE, voornaam COLLATE NOCASE")
    fun all(): Flow<List<Member>>

    @Upsert
    suspend fun upsert(member: Member)

    @Insert
    suspend fun insertAll(members: List<Member>)

    @Query("DELETE FROM members")
    suspend fun deleteAll()

    @Delete
    suspend fun delete(member: Member)
}

@Database(entities = [Member::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: android.content.Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext, AppDatabase::class.java, "ledenlijst.db"
                ).build().also { instance = it }
            }
    }
}
