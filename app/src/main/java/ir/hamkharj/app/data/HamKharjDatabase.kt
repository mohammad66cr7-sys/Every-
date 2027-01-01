package ir.hamkharj.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PersonEntity::class, PersonalDebtEntity::class, DebtPaymentEntity::class, GroupExpenseEntity::class, ExpenseShareEntity::class],
    version = 1,
    exportSchema = true
)
abstract class HamKharjDatabase : RoomDatabase() {
    abstract fun dao(): HamKharjDao
    companion object {
        @Volatile private var INSTANCE: HamKharjDatabase? = null
        fun get(context: Context): HamKharjDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, HamKharjDatabase::class.java, "hamkharj.db").build().also { INSTANCE = it }
        }
    }
}
