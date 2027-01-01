package ir.hamkharj.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PersonEntity::class, PersonalDebtEntity::class, DebtPaymentEntity::class,
        GroupExpenseEntity::class, ExpenseShareEntity::class,
        ExpenseGroupEntity::class, GroupMemberEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class HamKharjDatabase : RoomDatabase() {
    abstract fun dao(): HamKharjDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS expense_groups (id TEXT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS group_members (groupId TEXT NOT NULL, personId TEXT NOT NULL, PRIMARY KEY(groupId, personId))")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE personal_debts ADD COLUMN dueDateEpochDay INTEGER")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN paymentType TEXT NOT NULL DEFAULT 'CASH'")
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN status TEXT NOT NULL DEFAULT 'APPROVED'")
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN submittedByPersonId TEXT")
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN reviewedByPersonId TEXT")
            }
        }

        @Volatile private var INSTANCE: HamKharjDatabase? = null

        fun get(context: Context): HamKharjDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                HamKharjDatabase::class.java,
                "hamkharj.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { INSTANCE = it }
        }
    }
}
